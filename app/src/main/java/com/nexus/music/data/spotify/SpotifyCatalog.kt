package com.nexus.music.data.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Spotify as a catalogue and metadata source.
 *
 * Spotify never provides audio here: its catalogue is used to find a recording, and the audio is
 * played through the existing YouTube Music backend. The catalogue requires an access token from
 * the user's own Spotify sign-in (PKCE, see [com.nexus.music.data.catalog.SpotifyWebApi]);
 * Spotify answers 403 to anonymous requests.
 */
internal object SpotifyCatalog {

    private const val API = "https://api.spotify.com/v1"
    private const val PAGE = 20

    /** Album images are offered at several sizes; this is the largest Spotify publishes. */
    const val COVER_SIZE = 640

    internal data class Track(
        val id: String,
        val title: String,
        val artists: List<String>,
        val album: String,
        val durationMs: Long,
        val coverUrl: String?,
        val isrc: String?,
        val releaseDate: String?
    ) {
        val artistLine: String get() = artists.joinToString(", ")
    }

    internal data class Page(val tracks: List<Track>, val nextOffset: Int?, val total: Int)

    suspend fun searchTracks(token: String, query: String, offset: Int = 0): Page =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val json = request("$API/search?q=$encoded&type=track&limit=$PAGE&offset=$offset", token)
            val block = json.optJSONObject("tracks")
                ?: throw IOException("Пустой ответ поиска Spotify")
            val items = block.optJSONArray("items") ?: JSONArray()
            val tracks = (0 until items.length()).mapNotNull { items.optJSONObject(it)?.toTrack() }
            val total = block.optInt("total", 0)
            Page(
                tracks = tracks,
                nextOffset = if (offset + PAGE < total && tracks.isNotEmpty()) offset + PAGE else null,
                total = total
            )
        }

    private fun JSONObject.toTrack(): Track? {
        val id = optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = optString("name").trim().takeIf { it.isNotEmpty() } ?: return null
        val artists = optJSONArray("artists").strings("name")
        val album = optJSONObject("album")
        val images = album?.optJSONArray("images")
        val cover = images?.let { list ->
            (0 until list.length())
                .mapNotNull { list.optJSONObject(it) }
                .maxByOrNull { it.optInt("width", 0) }
                ?.optString("url")
                ?.takeIf { it.startsWith("https://") }
        }
        return Track(
            id = id,
            title = title,
            artists = artists,
            album = album?.optString("name").orEmpty(),
            durationMs = optLong("duration_ms"),
            coverUrl = cover,
            isrc = optJSONObject("external_ids")?.optString("isrc")?.takeIf { it.isNotBlank() },
            releaseDate = album?.optString("release_date")?.takeIf { it.isNotBlank() }
        )
    }

    private fun JSONArray?.strings(key: String): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it)?.optString(key)?.takeIf(String::isNotBlank) }
    }

    private fun request(url: String, token: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code == 401) throw IOException("Сессия Spotify истекла, войдите снова")
            if (code == 403) throw IOException("Spotify недоступен без входа в аккаунт")
            if (code !in 200..299) throw IOException("Spotify ответил HTTP $code")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }
}
