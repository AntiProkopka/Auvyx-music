package com.nexus.music.data.backup

import android.content.ContentResolver
import android.net.Uri
import androidx.room.withTransaction
import com.nexus.music.data.db.*
import com.nexus.music.data.settings.SettingsStore
import org.json.JSONObject

internal object LibraryImport {
    private fun JSONObject.rows(table: String): List<JSONObject> {
        val array = getJSONArray(table)
        return List(array.length(), array::getJSONObject)
    }
    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)

    suspend fun read(resolver: ContentResolver, uri: Uri, db: NexusDatabase, settings: SettingsStore) {
        val raw = requireNotNull(resolver.openInputStream(uri)).bufferedReader().use { input ->
            val out = StringBuilder()
            val buf = CharArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                require(out.length + n <= 32 * 1024 * 1024) { "Копия крупнее 32 МБ" }
                out.append(buf, 0, n)
            }
            out.toString()
        }
        val root = JSONObject(raw)
        require(root.getString("format") == "auvyx-library" && root.getInt("version") in 1..2) { "Неподдерживаемая версия" }
        val tables = root.getJSONObject("tables")
        val prefs = root.getJSONObject("settings")
        db.withTransaction {
            val tracks = mutableMapOf<Long, Long>()
            val playlists = mutableMapOf<Long, Long>()
            val dao = db.trackDao()
            val sql = db.openHelper.writableDatabase
            val existing = dao.getAll().associateBy { it.uri }.toMutableMap()
            for (row in tables.rows("tracks").sortedBy { it.getString("source") == "moment" }) {
                val old = row.getLong("id")
                val source = row.getString("source")
                val path = row.getString("uri")
                require(old > 0 && old !in tracks)
                require(source in setOf("local","soundcloud","spotify","youtube","moment","yandex","vk"))
                if (source == "yandex" || source == "vk") {
                    val sourceId = requireNotNull(row.text("sourceId"))
                    val pattern = if (source == "yandex") Regex("[0-9]+") else Regex("-?[0-9]+_[0-9]+")
                    require(pattern.matches(sourceId))
                    require(path == "auvyx-$source://track/$sourceId")
                    require(row.text("sourceUrl") == null)
                }
                if (source == "local") require(Uri.parse(path).scheme == "content")
                var item = TrackEntity(uri = path, title = row.getString("title"), artist = row.getString("artist"),
                    album = row.getString("album"), addedAt = row.getLong("addedAt"), durationMs = row.getLong("durationMs"),
                    isFavorite = row.getInt("isFavorite") == 1, source = source, sourceId = row.text("sourceId") ?: path.takeIf { source == "local" },
                    sourceUrl = row.text("sourceUrl"), artistId = row.text("artistId"),
                    artworkUri = row.text("artworkUri")?.takeIf { it.startsWith("https://") })
                if (source == "moment") {
                    val parentId = tracks.getValue(row.getLong("momentSourceId"))
                    val original = dao.getByIds(listOf(parentId)).single()
                    val moment = TrackMoment(requireNotNull(item.sourceId), parentId,
                        row.getLong("momentStartMs"), row.getLong("momentEndMs"), item.title)
                    require(path == "auvyx-moment://track/${moment.id}")
                    val virtual = favoriteMomentTrack(original, moment)
                    item = virtual.copy(addedAt = item.addedAt, isFavorite = item.isFavorite)
                }
                val prior = existing[path] ?: item.sourceId?.let { dao.getBySourceId(source, it) }
                if (source == "moment" && prior != null) {
                    require(prior.source == "moment" && prior.momentSourceId == item.momentSourceId &&
                        prior.momentStartMs == item.momentStartMs && prior.momentEndMs == item.momentEndMs) {
                        "В копии найден конфликт идентификатора момента"
                    }
                }
                val id = prior?.id ?: dao.insertOrIgnore(item)
                require(id > 0)
                if (item.isFavorite) dao.setFavorite(id, true)
                if (row.has("personalTitle")) {
                    fun personal(key: String) = row.text(key)?.also { require(it.length <= 240) }
                    val art = row.text("personalArtworkUri")?.takeIf {
                        it.length <= 4096 && (it.startsWith("https://") || it.startsWith("content://"))
                    }
                    val title = personal("personalTitle")
                    val artist = personal("personalArtist")
                    val album = personal("personalAlbum")
                    if (title != null || artist != null || album != null || art != null)
                        dao.setPersonalMetadata(id, title, artist, album, art)
                }
                existing[path] = item.copy(id = id)
                tracks[old] = id
            }
            for (row in tables.rows("tracks")) {
                if (!row.isNull("replacementTrackId")) {
                    val original = tracks.getValue(row.getLong("id"))
                    val candidate = tracks.getValue(row.getLong("replacementTrackId"))
                    dao.replaceAudio(original, candidate)
                }
            }
            val lists = db.playlistDao()
            for (row in tables.rows("playlists")) {
                val old = row.getLong("id")
                require(old > 0 && old !in playlists)
                val name = row.getString("name")
                val created = row.getLong("createdAt")
                val id = sql.query("SELECT id FROM playlists WHERE name=? AND createdAt=? ORDER BY id LIMIT 1", arrayOf(name, created)).use {
                    if (it.moveToFirst()) it.getLong(0) else null
                } ?: lists.insertPlaylist(PlaylistEntity(name = name, createdAt = created))
                playlists[old] = id
            }
            for (row in tables.rows("playlist_tracks").sortedBy { it.getInt("position") }) {
                val list = playlists.getValue(row.getLong("playlistId"))
                val track = tracks.getValue(row.getLong("trackId"))
                if (lists.contains(list, track) == 0) lists.insertLink(PlaylistTrackEntity(
                    playlistId = list, trackId = track, position = lists.nextPosition(list)))
            }
            for (row in tables.rows("history")) {
                val track = tracks.getValue(row.getLong("trackId"))
                val time = row.getLong("playedAt")
                sql.execSQL("INSERT INTO history(trackId,playedAt) SELECT ?,? WHERE NOT EXISTS (SELECT 1 FROM history WHERE trackId=? AND playedAt=?)",
                    arrayOf(track,time,track,time))
            }
            if (tables.has("listening_spans")) for (row in tables.rows("listening_spans")) {
                val id = java.util.UUID.fromString(row.getString("id")).toString()
                val track = tracks.getValue(row.getLong("trackId"))
                val day = row.getLong("epochDay")
                val millis = row.getLong("listenedMs")
                require(day in -719162L..2932896L && millis in 0L..172800000L)
                db.listeningSpans().save(ListeningSpan(id, track, day, millis))
            }
            val queueRows = tables.rows("play_queue").sortedBy { it.getInt("position") }
                .mapNotNull { row -> tracks[row.getLong("trackId")]?.let { row.getInt("position") to it } }
            val queue = queueRows.mapIndexed { i, row -> QueueEntity(i, row.second) }
            val restoreQueue = queue.isNotEmpty() && db.queueDao().getAll().isEmpty()
            if (restoreQueue) {
                val oldIndex = prefs.optInt("queue_index", 0)
                val newIndex = queueRows.indexOfFirst { it.first >= oldIndex }.takeIf { it >= 0 } ?: queueRows.lastIndex
                prefs.put("queue_index", newIndex)
                if (queueRows[newIndex].first != oldIndex) prefs.put("queue_position", 0L)
                db.queueDao().replace(queue)
            }
            restoreTrackTools(tables, tracks, db, playlists)
            settings.restoreSettings(prefs, tracks, if (restoreQueue) queue.size else 0)
        }
    }
}
