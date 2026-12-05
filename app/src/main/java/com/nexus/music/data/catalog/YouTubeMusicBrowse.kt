package com.nexus.music.data.catalog

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * YouTube Music metadata through the public InnerTube endpoint that the music web client uses.
 *
 * NewPipeExtractor, which powers playback here, exposes videos but no artist or album entities, so
 * this client reads the same `browse` payload the YouTube Music site renders. Only metadata is
 * taken from it — audio keeps going through NewPipe, so the working playback backend is untouched.
 *
 * Verified against the live service: artist browse answers with a description, an avatar, top songs
 * and album ids (`MPREb…`), and album browse answers with the ordered track list.
 */
internal object YouTubeMusicBrowse {

    private const val ENDPOINT = "https://music.youtube.com/youtubei/v1"
    private const val CLIENT_VERSION = "1.20240701.00.00"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val ARTWORK_PIXELS = 700
    private val SQUARE_SIZE_PATTERN = Regex("=w\\d+-h\\d+")
    private val YEAR_PATTERN = Regex("\\b(19|20)\\d{2}\\b")

    internal data class ArtistRef(val id: String, val name: String, val artwork: String?, val subtitle: String?)

    internal data class AlbumRef(
        val id: String,
        val title: String,
        val artist: String?,
        val year: String?,
        val artwork: String?
    )

    internal data class Artist(
        val id: String,
        val name: String,
        val artwork: String?,
        val description: String?,
        val songs: List<YouTubeVideo>,
        val albums: List<AlbumRef>
    )

    internal data class Album(
        val id: String,
        val title: String,
        val artist: String?,
        val artistId: String?,
        val year: String?,
        val artwork: String?,
        val tracks: List<YouTubeVideo>
    )

    // ------------------------------------------------------------------ calls

    suspend fun searchArtists(query: String): List<ArtistRef> = withContext(Dispatchers.IO) {
        val json = search(query)
        rows(json).mapNotNull { row ->
            val id = row.targets.firstOrNull { it.first == PAGE_ARTIST }?.second
                ?: return@mapNotNull null
            ArtistRef(id, row.title, row.artwork, row.subtitle.takeIf { it.isNotBlank() })
        }
            .distinctBy { it.id }
    }

    suspend fun searchAlbums(query: String): List<AlbumRef> = withContext(Dispatchers.IO) {
        val json = search(query)
        rows(json).mapNotNull { row ->
            val id = row.targets.firstOrNull { it.first == PAGE_ALBUM }?.second
                ?: return@mapNotNull null
            AlbumRef(
                    id = id,
                    title = row.title,
                    artist = row.subtitle.substringBefore('•').trim().takeIf { it.isNotBlank() },
                    year = YEAR_PATTERN.find(row.subtitle)?.value,
                    artwork = row.artwork
                )
            }
            .distinctBy { it.id }
    }

    suspend fun artist(id: String): Artist = withContext(Dispatchers.IO) {
        val json = browse(id)
        val header = header(json)
        val name = header.title.takeIf { it.isNotBlank() } ?: "Исполнитель"
        val all = rows(json)
        val songs = all.filter { it.videoId != null && it.pageType != PAGE_ALBUM }
            .mapNotNull { it.toVideo(name) }
            .distinctBy { it.videoId }
            .take(100)
        val albums = all.mapNotNull { row ->
                val albumId = row.targets.firstOrNull { it.first == PAGE_ALBUM }?.second
                    ?: return@mapNotNull null
                AlbumRef(
                    id = albumId,
                    title = row.title,
                    artist = name,
                    year = YEAR_PATTERN.find(row.subtitle)?.value,
                    artwork = row.artwork
                )
            }
            .distinctBy { it.id }
        Artist(
            id = id,
            name = name,
            artwork = header.artwork,
            description = header.description.takeIf { it.isNotBlank() },
            songs = songs,
            albums = albums
        )
    }

    suspend fun album(id: String): Album = withContext(Dispatchers.IO) {
        val json = browse(id)
        val header = header(json)
        val artistRow = rows(json).firstOrNull { row -> row.targets.any { it.first == PAGE_ARTIST } }
        val artistName = artistRow?.title
            ?: header.subtitle.substringBefore('•').trim().takeIf { it.isNotBlank() }
        val tracks = rows(json)
            .filter { it.videoId != null }
            .mapNotNull { it.toVideo(artistName.orEmpty()) }
            .distinctBy { it.videoId }
        Album(
            id = id,
            title = header.title.takeIf { it.isNotBlank() } ?: "Альбом",
            artist = artistName,
            artistId = artistRow?.targets?.firstOrNull { it.first == PAGE_ARTIST }?.second,
            year = YEAR_PATTERN.find(header.subtitle)?.value,
            artwork = header.artwork,
            tracks = tracks
        )
    }

    // -------------------------------------------------------------- transport

    private fun context(): JSONObject = JSONObject()
        .put("client", JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", CLIENT_VERSION)
            .put("hl", "en")
            .put("gl", "US"))

    private fun search(query: String): JSONObject = post("search", JSONObject()
        .put("context", context())
        .put("query", query.trim()))

    private fun browse(browseId: String): JSONObject = post("browse", JSONObject()
        .put("context", context())
        .put("browseId", browseId))

    private fun post(path: String, body: JSONObject): JSONObject {
        val connection = (URL("$ENDPOINT/$path?prettyPrint=false").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Goog-Api-Format-Version", "2")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("YouTube Music ответил HTTP $code")
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    // ---------------------------------------------------------------- parsing

    private const val PAGE_ARTIST = "MUSIC_PAGE_TYPE_ARTIST"
    private const val PAGE_ALBUM = "MUSIC_PAGE_TYPE_ALBUM"

    /** One list entry of the music web client, normalised from either renderer shape. */
    private data class Row(
        val title: String,
        val subtitle: String,
        val videoId: String?,
        val browseId: String?,
        val pageType: String?,
        val artwork: String?,
        val durationMs: Long,
        /** Every typed browse target of the row, e.g. the artist link and the album link. */
        val targets: List<Pair<String, String>> = emptyList()
    )

    private data class Header(val title: String, val subtitle: String, val description: String, val artwork: String?)

    private fun header(json: JSONObject): Header {
        var result = Header("", "", "", null)
        walk(json) { node ->
            if (result.title.isNotEmpty()) return@walk
            val header = node.optJSONObject("musicImmersiveHeaderRenderer")
                ?: node.optJSONObject("musicVisualHeaderRenderer")
                ?: node.optJSONObject("musicDetailHeaderRenderer")
                ?: node.optJSONObject("musicResponsiveHeaderRenderer")
                ?: return@walk
            val title = text(header.optJSONObject("title"))
            if (title.isBlank()) return@walk
            val subtitle = text(header.optJSONObject("subtitle"))
                .ifBlank { text(header.optJSONObject("straplineTextOne")) }
            val description = text(header.optJSONObject("description"))
            result = Header(title, subtitle, description, artworkOf(header))
        }
        return result
    }

    private fun rows(json: JSONObject): List<Row> {
        val collected = mutableListOf<Row>()
        walk(json) { node ->
            val responsive = node.optJSONObject("musicResponsiveListItemRenderer")
            if (responsive != null) {
                collected += responsive.toRow()
                return@walk
            }
            val twoRow = node.optJSONObject("musicTwoRowItemRenderer")
            if (twoRow != null) collected += twoRow.toRow()
        }
        return collected.filter { it.title.isNotBlank() }
    }

    private fun JSONObject.toRow(): Row {
        // Search rows carry the name in the first flex column and have no `title` field at all.
        val flex = optJSONArray("flexColumns")
        val columns = mutableListOf<String>()
        if (flex != null) {
            for (index in 0 until flex.length()) {
                val column = flex.optJSONObject(index)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?: continue
                text(column.optJSONObject("text")).takeIf { it.isNotBlank() }?.let { columns += it }
            }
        }
        val explicitTitle = text(optJSONObject("title"))
        val title = explicitTitle.ifBlank { columns.firstOrNull().orEmpty() }
        val subtitleParts = if (explicitTitle.isBlank()) columns.drop(1) else columns
        val twoRowSubtitle = text(optJSONObject("subtitle")).takeIf { it.isNotBlank() }
        val subtitle = (subtitleParts.ifEmpty { listOfNotNull(twoRowSubtitle) }).joinToString(" • ")
        val endpoint = navigationEndpoint(this)
        return Row(
            title = title,
            subtitle = subtitle,
            videoId = endpoint.first,
            browseId = endpoint.second,
            pageType = endpoint.third,
            artwork = artworkOf(this),
            durationMs = durationOf(subtitle),
            targets = typedTargets(this)
        )
    }

    private fun Row.toVideo(fallbackArtist: String): YouTubeVideo? {
        val id = videoId ?: return null
        if (!isYouTubeVideoId(id)) return null
        val artist = subtitle.split("•").firstOrNull()?.trim()
            ?.takeIf { it.isNotBlank() && !it.any(Char::isDigit) }
            ?: fallbackArtist
        return YouTubeVideo(
            videoId = id,
            title = title,
            channelTitle = artist,
            durationMs = durationMs,
            artwork = artwork,
            channelId = null
        )
    }

    /**
     * Returns `(videoId, browseId, pageType)` of the row's primary target.
     *
     * A row carries several browse endpoints — the overflow menu links to the artist, the album
     * and the playlist — and most of them are untyped. The typed endpoint is the one the row
     * itself points at, so it wins over the first link found.
     */
    private fun navigationEndpoint(item: JSONObject): Triple<String?, String?, String?> {
        var videoId: String? = null
        var typedId: String? = null
        var typedType: String? = null
        var anyId: String? = null
        walk(item) { node ->
            if (videoId == null) {
                node.optJSONObject("watchEndpoint")?.optString("videoId")
                    ?.takeIf { it.isNotBlank() }?.let { videoId = it }
                node.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId")
                    ?.takeIf { it.startsWith("RDAMVM") }?.removePrefix("RDAMVM")?.let { videoId = it }
            }
            val endpoint = node.optJSONObject("browseEndpoint") ?: return@walk
            val id = endpoint.optString("browseId").takeIf { it.isNotBlank() }
            if (id != null && anyId == null) anyId = id
            if (typedType != null) return@walk
            val type = endpoint.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
                ?.takeIf { it.isNotBlank() } ?: return@walk
            typedType = type
            typedId = id
        }
        return Triple(videoId, typedId ?: anyId, typedType)
    }

    /** Every `(pageType, browseId)` pair the row points at, in payload order. */
    private fun typedTargets(item: JSONObject): List<Pair<String, String>> {
        val found = LinkedHashMap<String, String>()
        walk(item) { node ->
            val endpoint = node.optJSONObject("browseEndpoint") ?: return@walk
            val id = endpoint.optString("browseId").takeIf { it.isNotBlank() } ?: return@walk
            val type = endpoint.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
                ?.takeIf { it.isNotBlank() } ?: return@walk
            if (type !in found) found[type] = id
        }
        return found.map { it.key to it.value }
    }

    private fun artworkOf(item: JSONObject): String? {
        val thumbnails = mutableListOf<JSONObject>()
        walk(item) { node ->
            node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.let { array ->
                for (index in 0 until array.length()) array.optJSONObject(index)?.let { thumbnails += it }
            }
            node.optJSONArray("thumbnails")?.let { array ->
                for (index in 0 until array.length()) array.optJSONObject(index)?.let { thumbnails += it }
            }
        }
        val best = thumbnails.filter { it.optString("url").startsWith("https://") }
            .maxByOrNull { it.optInt("width") } ?: return null
        val url = best.optString("url")
        return if (SQUARE_SIZE_PATTERN.containsMatchIn(url)) {
            url.replace(SQUARE_SIZE_PATTERN, "=w$ARTWORK_PIXELS-h$ARTWORK_PIXELS")
        } else url
    }

    /** Reads `runs[].text` or `simpleText` of a text node. */
    private fun text(node: JSONObject?): String {
        if (node == null) return ""
        node.optString("simpleText").takeIf { it.isNotBlank() }?.let { return it.trim() }
        val runs = node.optJSONArray("runs") ?: return ""
        val builder = StringBuilder()
        for (index in 0 until runs.length()) {
            builder.append(runs.optJSONObject(index)?.optString("text").orEmpty())
        }
        return builder.toString().trim()
    }

    private fun durationOf(subtitle: String): Long {
        val match = Regex("\\b(\\d{1,2}:\\d{2}(?::\\d{2})?)\\b").find(subtitle) ?: return 0L
        val parts = match.value.split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000
            else -> 0L
        }
    }

    /** Visits every object of the payload, including nested arrays. */
    private fun walk(node: Any?, visit: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> {
                visit(node)
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    walk(node.opt(key), visit)
                }
            }
            is JSONArray -> for (index in 0 until node.length()) walk(node.opt(index), visit)
        }
    }
}
