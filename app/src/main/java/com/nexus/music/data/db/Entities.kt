package com.nexus.music.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nexus.music.data.catalog.isYouTubeVideoId

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["uri"], unique = true),
        Index(value = ["source", "sourceId"], unique = true),
        Index("momentSourceId"),
        Index("replacementTrackId")
    ]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val addedAt: Long,
    val isFavorite: Boolean = false,
    val artworkUri: String? = null,
    @ColumnInfo(defaultValue = "'local'") val source: String = "local",
    val sourceId: String? = null,
    val sourceUrl: String? = null,
    val artistId: String? = null,
    /** JSON array of `{"id":"…","name":"…"}` so every credited artist stays reachable. */
    val artistIds: String? = null,
    /** Provider album identifier, so the album page opens by id instead of by title. */
    val albumId: String? = null,
    val downloadedPath: String? = null,
    val personalTitle: String? = null,
    val personalArtist: String? = null,
    val personalAlbum: String? = null,
    val personalArtworkUri: String? = null,
    val momentSourceId: Long? = null,
    val momentStartMs: Long? = null,
    val momentEndMs: Long? = null,
    val momentAudioUri: String? = null,
    val replacementTrackId: Long? = null,
    val replacementAudioUri: String? = null
)

/** One credited artist of a track, kept with its provider id so same-named artists never merge. */
internal data class ArtistCredit(val id: String, val name: String)

/**
 * Every artist credited on the track. Rows written before the credit list existed fall back to
 * the single stored artist id, so old catalogue entries still open the right page.
 */
internal fun TrackEntity.artistCredits(): List<ArtistCredit> {
    val raw = artistIds?.takeIf { it.isNotBlank() }
    if (raw != null) {
        val parsed = runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                val id = entry.optString("id").trim()
                val name = entry.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) null else ArtistCredit(id, name)
            }
        }.getOrNull()
        if (!parsed.isNullOrEmpty()) return parsed
    }
    val id = artistId?.takeIf { it.isNotBlank() } ?: return emptyList()
    val name = artist.trim()
    return if (name.isEmpty()) emptyList() else listOf(ArtistCredit(id, name))
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "playlist_tracks",
    foreignKeys = [
        ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("playlistId"), Index("trackId")]
)
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val trackId: Long,
    val position: Int
)

@Entity(
    tableName = "history",
    foreignKeys = [ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackId")]
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val playedAt: Long
)

@Entity(tableName = "play_queue")
data class QueueEntity(
    @PrimaryKey val position: Int,
    val trackId: Long
)

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val trackCount: Int
)

internal val TrackEntity.hasEnabledSource: Boolean
    get() = (source == "youtube" && isYouTubeVideoId(sourceId)) || hasPlayableSource

internal val TrackEntity.hasPlayableSource: Boolean
    get() = source == "local" || source == "soundcloud" ||
        // Catalogue sources resolve their signed audio URL lazily when ExoPlayer prepares the
        // item, so a stored address can never go stale. Each keeps its own id validation.
        (source == "youtube" && isYouTubeVideoId(sourceId)) ||
        (source == "yandex" && isYandexTrackId(sourceId)) ||
        (source == "moment" &&
        momentSourceId != null && momentStartMs != null && momentEndMs != null &&
        momentStartMs >= 0L && momentEndMs > momentStartMs &&
        durationMs == momentEndMs - momentStartMs && !momentAudioUri.isNullOrBlank())

private val yandexTrackIdPattern = Regex("\\d{1,20}")

/** Yandex Music track ids are numeric; anything else is not a playable identity. */
internal fun isYandexTrackId(id: String?): Boolean = id != null && yandexTrackIdPattern.matches(id)

internal fun availableAlbumTitle(title: String, source: String?): String? = title.trim().takeIf {
    it.isNotEmpty() && !it.equals("Неизвестный альбом", ignoreCase = true) &&
        !(source == "soundcloud" && it.equals("SoundCloud", ignoreCase = true))
}

internal fun TrackEntity.displayMetadata(): TrackEntity = copy(
    title = personalTitle ?: title,
    artist = personalArtist ?: artist,
    album = personalAlbum ?: album,
    artworkUri = personalArtworkUri ?: artworkUri
)

internal fun favoriteMomentTrack(source: TrackEntity, moment: TrackMoment): TrackEntity {
    require(source.source in setOf("local", "soundcloud") && source.id == moment.trackId)
    val end = requireNotNull(moment.endMs) { "Выберите диапазон, а не точку" }
    validateRange(moment.startMs, end, source.durationMs.takeIf { it > 0 })
    val display = source.displayMetadata()
    return TrackEntity(uri = "auvyx-moment://track/${moment.id}", title = moment.name,
        artist = display.artist, album = display.album, durationMs = end - moment.startMs,
        addedAt = System.currentTimeMillis(), isFavorite = true, artworkUri = display.artworkUri,
        source = "moment", sourceId = moment.id, sourceUrl = source.sourceUrl, artistId = source.artistId,
        momentSourceId = source.id, momentStartMs = moment.startMs, momentEndMs = end,
        momentAudioUri = if (source.source == "local") source.uri else android.net.Uri.Builder()
            .scheme("auvyx-sc").authority("track").appendQueryParameter("url", source.sourceUrl ?: source.uri).build().toString())
}

internal fun TrackEntity.originalAudioUri(): String = when (source) {
    "local" -> uri
    "soundcloud" -> android.net.Uri.Builder().scheme("auvyx-sc").authority("track")
        .appendQueryParameter("url", sourceUrl ?: uri).build().toString()
    else -> error("Этот источник нельзя использовать как замену")
}

internal fun validReplacement(original: TrackEntity, candidate: TrackEntity): Boolean =
    original.id != candidate.id && original.source in setOf("local", "soundcloud") &&
        candidate.source in setOf("local", "soundcloud") && candidate.replacementTrackId == null &&
        candidate.durationMs > 0L && original.originalAudioUri() != candidate.originalAudioUri()
