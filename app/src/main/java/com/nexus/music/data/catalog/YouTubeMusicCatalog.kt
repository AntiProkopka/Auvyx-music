package com.nexus.music.data.catalog

import android.net.Uri
import com.nexus.music.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class CatalogKind { Songs }

internal data class YouTubeVideo(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val durationMs: Long,
    val artwork: String?
) {
    init {
        require(isYouTubeVideoId(videoId) && title.isNotBlank() && durationMs > 0)
    }
}

internal data class YouTubeVideoPage(val videos: List<YouTubeVideo>, val nextPageToken: String?)

private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

internal fun isYouTubeVideoId(id: String?) = id != null && videoIdPattern.matches(id)

internal object YouTubeMusicCatalog {
    private val api = YouTubeDataApi(BuildConfig.YOUTUBE_API_KEY)
    val isConfigured: Boolean get() = api.isConfigured

    suspend fun searchVideos(query: String, pageToken: String? = null) =
        withContext(Dispatchers.IO) { api.searchVideos(query, pageToken) }

    // The legacy, currently unused catalog view also reads from the official API.
    suspend fun search(query: String, kind: CatalogKind) = when (kind) {
        CatalogKind.Songs -> searchVideos(query).videos
    }
}

internal class YouTubeDataApi(
    private val key: String,
    private val get: (Uri) -> JSONObject = ::getYouTubeJson
) {
    val isConfigured: Boolean get() = key.isNotBlank()

    fun searchVideos(query: String, pageToken: String? = null): YouTubeVideoPage {
        if (!isConfigured) throw IOException("Поиск YouTube недоступен")
        val search = request(
            "search", "part" to "id", "type" to "video", "videoCategoryId" to MUSIC_CATEGORY,
            "maxResults" to "25", "q" to query.trim(), "pageToken" to pageToken
        )
        val ids = search.items().mapNotNull { item ->
            item.optJSONObject("id")?.text("videoId")?.takeIf(::isYouTubeVideoId)
        }.distinct()
        val next = search.text("nextPageToken")
        if (ids.isEmpty()) return YouTubeVideoPage(emptyList(), next)

        val byId = request("videos", "part" to "snippet,contentDetails", "id" to ids.joinToString(","))
            .items().mapNotNull(::parseVideo).associateBy(YouTubeVideo::videoId)
        return YouTubeVideoPage(ids.mapNotNull(byId::get), next)
    }

    private fun request(path: String, vararg params: Pair<String, String?>): JSONObject {
        val uri = Uri.Builder().scheme("https").authority("www.googleapis.com")
            .appendPath("youtube").appendPath("v3").appendPath(path)
        for ((name, value) in params) {
            if (value != null) uri.appendQueryParameter(name, value)
        }
        return get(uri.appendQueryParameter("key", key).build())
    }

    private fun parseVideo(item: JSONObject): YouTubeVideo? {
        val id = item.text("id")?.takeIf(::isYouTubeVideoId) ?: return null
        val snippet = item.optJSONObject("snippet") ?: return null
        if (snippet.text("categoryId") != MUSIC_CATEGORY ||
            snippet.text("liveBroadcastContent") in setOf("live", "upcoming")) return null
        val title = snippet.text("title") ?: return null
        val duration = item.optJSONObject("contentDetails")?.text("duration") ?: return null
        val durationMs = try {
            Duration.parse(duration).toMillis()
        } catch (_: DateTimeParseException) {
            return null
        } catch (_: ArithmeticException) {
            return null
        }
        if (durationMs <= 0L) return null
        val thumbnails = snippet.optJSONObject("thumbnails")
        val artwork = listOf("high", "medium", "default").firstNotNullOfOrNull { size ->
            thumbnails?.optJSONObject(size)?.text("url")?.takeIf { Uri.parse(it).scheme == "https" }
        }
        return YouTubeVideo(id, title, snippet.text("channelTitle").orEmpty(), durationMs, artwork)
    }

    private fun JSONObject.items(): List<JSONObject> {
        val array = getJSONArray("items")
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun JSONObject.text(key: String) = (opt(key) as? String)?.trim()?.takeIf(String::isNotEmpty)

    private companion object {
        const val MUSIC_CATEGORY = "10"
    }
}

private fun getYouTubeJson(uri: Uri): JSONObject {
    val connection = URL(uri.toString()).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("Accept", "application/json")
        val status = connection.responseCode
        if (status != HttpURLConnection.HTTP_OK) throw IOException("YouTube Data API HTTP $status")
        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
    } finally {
        connection.disconnect()
    }
}
