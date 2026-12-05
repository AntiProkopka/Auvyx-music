package com.nexus.music.data.yandex

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Client for the Yandex Music API.
 *
 * Catalogue endpoints (search, album, artist) answer anonymously; audio does not — `download-info`
 * returns a preview-only entry until an OAuth token is supplied, which is why [token] exists.
 *
 * Verified against the live service: search returns 20 tracks per page with a real total, album
 * and artist pages resolve, and `coverUri` yields a genuine 700 px JPEG when `%%` is replaced.
 */
internal object YandexMusic {

    private const val BASE = "https://api.music.yandex.net"
    private const val CLIENT = "YandexMusicAndroid/24023621"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Cover edge requested from the avatar service; the source serves the original at any size. */
    const val COVER_SIZE = 700

    /** Page size for artist catalogue and discography requests; the API accepts up to 100. */
    const val PAGE_SIZE = 50

    /** OAuth token of the signed-in account. Null means catalogue-only (preview) access. */
    @Volatile
    var token: String? = null

    val isAuthorized: Boolean get() = !token.isNullOrBlank()

    // ------------------------------------------------------------------ model

    internal data class Artist(val id: Long, val name: String, val coverUri: String? = null)

    internal data class Album(
        val id: Long,
        val title: String,
        val coverUri: String?,
        val year: Int?,
        val trackCount: Int,
        val artists: List<Artist> = emptyList(),
        val label: String? = null
    ) {
        val artistLine: String get() = artists.joinToString(", ") { it.name }
    }

    internal data class ArtistListPage(val artists: List<Artist>, val total: Int)

    internal data class AlbumListPage(val albums: List<Album>, val total: Int)

    internal data class ArtistLink(val title: String, val url: String)

    /**
     * Everything the artist page shows above the fold. `brief-info` answers with the artist, the
     * popular tracks and the discography in a single request; the API exposes no biography text.
     */
    internal data class ArtistPage(
        val artist: Artist,
        val coverUri: String?,
        val genres: List<String>,
        val popular: List<Track>,
        val albums: List<Album>,
        val links: List<ArtistLink>
    )

    internal data class Track(
        val id: String,
        val title: String,
        val artists: List<Artist>,
        val album: Album?,
        val durationMs: Long,
        val coverUri: String?,
        val available: Boolean
    ) {
        val artistLine: String get() = artists.joinToString(", ") { it.name }
    }

    internal data class TrackPage(val tracks: List<Track>, val page: Int, val total: Int)

    internal data class DownloadInfo(
        val codec: String,
        val bitrateKbps: Int,
        val preview: Boolean,
        val directUrl: String
    )

    // ----------------------------------------------------------------- calls

    suspend fun searchTracks(query: String, page: Int = 0): TrackPage = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val json = request("$BASE/search?text=$encoded&type=track&page=$page")
        val block = json.optJSONObject("result")?.optJSONObject("tracks")
            ?: throw IOException("Пустой ответ поиска Яндекс Музыки")
        val results = block.optJSONArray("results") ?: JSONArray()
        TrackPage(
            tracks = (0 until results.length()).mapNotNull { results.optJSONObject(it)?.toTrack() },
            page = page,
            total = block.optInt("total", 0)
        )
    }

    suspend fun albumWithTracks(albumId: Long): Pair<Album, List<Track>> = withContext(Dispatchers.IO) {
        val json = request("$BASE/albums/$albumId/with-tracks")
        val album = json.optJSONObject("result") ?: throw IOException("Альбом не найден")
        val tracks = mutableListOf<Track>()
        album.optJSONArray("volumes")?.let { volumes ->
            for (v in 0 until volumes.length()) {
                val volume = volumes.optJSONArray(v) ?: continue
                for (i in 0 until volume.length()) {
                    volume.optJSONObject(i)?.toTrack()?.let { tracks += it }
                }
            }
        }
        album.toAlbum(trackCount = tracks.size) to tracks
    }

    suspend fun artist(artistId: Long): Pair<Artist, String?> = withContext(Dispatchers.IO) {
        val json = request("$BASE/artists/$artistId")
        val artist = json.optJSONObject("result")?.optJSONObject("artist")
            ?: throw IOException("Исполнитель не найден")
        Artist(artist.optLong("id"), artist.optString("name")) to
            artist.optJSONObject("cover")?.optString("uri")?.takeIf { it.isNotBlank() }
    }

    /**
     * Verified against the live service: `brief-info` returns `artist`, `popularTracks`, `albums`
     * and `links`. It carries no biography — the public API does not expose one for any artist.
     */
    suspend fun artistPage(artistId: Long): ArtistPage = withContext(Dispatchers.IO) {
        val json = request("$BASE/artists/$artistId/brief-info")
        val result = json.optJSONObject("result") ?: throw IOException("Исполнитель не найден")
        val artist = result.optJSONObject("artist")?.toArtist()
            ?: throw IOException("Исполнитель не найден")
        val detail = runCatching { request("$BASE/artists/$artistId") }.getOrNull()
            ?.optJSONObject("result")?.optJSONObject("artist")
        val genres = detail?.optJSONArray("genres")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).trim().takeIf { it.isNotEmpty() }
            }
        }.orEmpty()
        ArtistPage(
            artist = artist,
            coverUri = detail?.optJSONObject("cover")?.optString("uri")?.takeIf { it.isNotBlank() }
                ?: artist.coverUri,
            genres = genres,
            popular = result.optJSONArray("popularTracks").toList { it.toTrack() }.filterNotNull(),
            albums = result.optJSONArray("albums").toList { it.toAlbum() },
            links = result.optJSONArray("links").toList {
                ArtistLink(it.optString("title"), it.optString("url"))
            }.filter { it.url.startsWith("https://") }
        )
    }

    /** Paged full catalogue of an artist. `pager.total` is the real track count of the artist. */
    suspend fun artistTracks(artistId: Long, page: Int, pageSize: Int = PAGE_SIZE): TrackPage =
        withContext(Dispatchers.IO) {
            val json = request("$BASE/artists/$artistId/tracks?page=$page&page-size=$pageSize")
            val result = json.optJSONObject("result") ?: throw IOException("Каталог недоступен")
            TrackPage(
                tracks = result.optJSONArray("tracks").toList { it.toTrack() }.filterNotNull(),
                page = page,
                total = result.optJSONObject("pager")?.optInt("total") ?: 0
            )
        }

    /** Paged discography of an artist, albums and singles together, newest first. */
    suspend fun artistAlbums(artistId: Long, page: Int, pageSize: Int = PAGE_SIZE): AlbumListPage =
        withContext(Dispatchers.IO) {
            val json = request("$BASE/artists/$artistId/direct-albums?page=$page&page-size=$pageSize")
            val result = json.optJSONObject("result") ?: throw IOException("Дискография недоступна")
            AlbumListPage(
                albums = result.optJSONArray("albums").toList { it.toAlbum() },
                total = result.optJSONObject("pager")?.optInt("total") ?: 0
            )
        }

    suspend fun searchArtists(query: String, page: Int = 0): ArtistListPage =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val json = request("$BASE/search?text=$encoded&type=artist&page=$page")
            val block = json.optJSONObject("result")?.optJSONObject("artists")
                ?: throw IOException("Пустой ответ поиска исполнителей")
            ArtistListPage(
                artists = block.optJSONArray("results").toList { it.toArtist() },
                total = block.optInt("total", 0)
            )
        }

    suspend fun searchAlbums(query: String, page: Int = 0): AlbumListPage =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val json = request("$BASE/search?text=$encoded&type=album&page=$page")
            val block = json.optJSONObject("result")?.optJSONObject("albums")
                ?: throw IOException("Пустой ответ поиска альбомов")
            AlbumListPage(
                albums = block.optJSONArray("results").toList { it.toAlbum() },
                total = block.optInt("total", 0)
            )
        }

    /**
     * Resolves the playable stream. Without a token Yandex returns a preview entry and the signed
     * media URL answers 404, so callers must check [DownloadInfo.preview] rather than assume audio.
     */
    suspend fun downloadInfo(trackId: String): DownloadInfo = withContext(Dispatchers.IO) {
        val json = request("$BASE/tracks/$trackId/download-info")
        val first = json.optJSONArray("result")?.optJSONObject(0)
            ?: throw IOException("Нет доступных аудиопотоков")
        val signed = first.optString("downloadInfoUrl")
        if (signed.isBlank()) throw IOException("Нет ссылки на аудиопоток")
        val xml = requestText(signed)
        val host = xmlTag(xml, "host")
        val path = xmlTag(xml, "path")
        val timestamp = xmlTag(xml, "ts")
        // Older responses use <sign>, current ones use <s>; both are the same value.
        val signature = xmlTag(xml, "sign").ifBlank { xmlTag(xml, "s") }
        if (host.isBlank() || path.isBlank() || signature.isBlank() || timestamp.isBlank()) {
            throw IOException("Некорректный ответ об аудиопотоке")
        }
        DownloadInfo(
            codec = first.optString("codec"),
            bitrateKbps = first.optInt("bitrateInKbps"),
            preview = first.optBoolean("preview", false),
            // Verified against the live service: without the /{ts} segment the CDN answers 404.
            directUrl = followRedirects("https://$host/get-mp3/$signature/$timestamp$path")
        )
    }

    /**
     * The API host answers 308 and points at a `strm-*.strm.yandex.net` node that serves the
     * actual bytes. Resolving the hop here means the player receives a URL that answers 206
     * directly, instead of depending on redirect handling inside the audio data source.
     */
    private fun followRedirects(startUrl: String): String {
        var current = startUrl
        repeat(5) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Range", "bytes=0-0")
                token?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "OAuth $it") }
            }
            try {
                val code = connection.responseCode
                if (code !in 300..399) return current
                val location = connection.getHeaderField("Location")
                if (location.isNullOrBlank()) return current
                current = location
            } finally {
                connection.disconnect()
            }
        }
        return current
    }

    /** Turns `…/a.21940-7/%%` into a real `https://…/700x700` URL. */
    internal fun coverUrl(coverUri: String?, size: Int = COVER_SIZE): String? {
        if (coverUri.isNullOrBlank()) return null
        val path = coverUri.replace("%%", "${size}x$size")
        return if (path.startsWith("http")) path else "https://$path"
    }

    // --------------------------------------------------------------- helpers

    private fun JSONObject.toTrack(): Track? {
        val id = opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: return null
        val title = optString("title").trim().takeIf { it.isNotEmpty() } ?: return null
        val artists = optJSONArray("artists").toList { it.toArtist() }
        val albums = optJSONArray("albums").toList { it.toAlbum() }
        return Track(
            id = id,
            title = title,
            artists = artists,
            album = albums.firstOrNull(),
            durationMs = optLong("durationMs"),
            coverUri = albums.firstOrNull()?.coverUri,
            available = optBoolean("available", true)
        )
    }

    private fun JSONObject.toArtist() = Artist(
        id = optLong("id"),
        name = optString("name"),
        coverUri = optJSONObject("cover")?.optString("uri")?.takeIf { it.isNotBlank() }
    )

    private fun JSONObject.toAlbum(trackCount: Int? = null) = Album(
        id = optLong("id"),
        title = optString("title"),
        coverUri = optString("coverUri").takeIf { it.isNotBlank() }
            ?: optJSONObject("cover")?.optString("uri")?.takeIf { it.isNotBlank() },
        year = optInt("year").takeIf { it > 0 },
        trackCount = trackCount ?: optInt("trackCount", 0),
        artists = optJSONArray("artists").toList { it.toArtist() },
        label = optJSONArray("labels")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
    )

    private inline fun <T> JSONArray?.toList(map: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it)?.let(map) }
    }

    private fun xmlTag(xml: String, tag: String): String =
        Regex("<$tag>(.*?)</$tag>").find(xml)?.groupValues?.get(1)?.trim().orEmpty()

    private fun request(url: String): JSONObject {
        val body = requestText(url)
        return try {
            JSONObject(body)
        } catch (e: Exception) {
            throw IOException("Некорректный ответ Яндекс Музыки", e)
        }
    }

    private fun requestText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("X-Yandex-Music-Client", CLIENT)
            setRequestProperty("Accept", "application/json")
            token?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "OAuth $it") }
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Яндекс Музыка ответила HTTP $code")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
