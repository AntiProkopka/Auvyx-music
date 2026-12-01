package com.nexus.music.data.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.IOException
import java.time.Duration

/** Independent catalog adapters. Credentials, if needed, belong to auvyx's
 * authorized integration. Catalog responses never establish audio rights. */
internal data class MusicCatalogEntry(
    val recording: CatalogRecording,
    val album: String = "",
    val artwork: String? = null,
    val pageUrl: String? = null
)

internal interface MusicCatalog {
    val provider: ProviderId
    suspend fun search(query: String): List<MusicCatalogEntry>
}

internal data class CatalogSearchResult(
    val tracks: Map<ProviderId, List<MusicCatalogEntry>>,
    val failed: Set<ProviderId>
)

internal class MusicCatalogSearch(private val catalogs: List<MusicCatalog>) {
    init { require(catalogs.map { it.provider }.distinct().size == catalogs.size) }

    suspend fun search(query: String): CatalogSearchResult = supervisorScope {
        if (query.isBlank()) return@supervisorScope CatalogSearchResult(emptyMap(), emptySet())
        val pending = catalogs.map { catalog ->
            async {
                val rows = try {
                    catalog.search(query.trim())
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: IOException) {
                    null
                } catch (_: org.json.JSONException) {
                    null
                }
                catalog.provider to rows
            }
        }
        val completed = pending.map { it.await() }
        CatalogSearchResult(
            completed.mapNotNull { (provider, rows) -> rows?.let { provider to it } }.toMap(),
            completed.filter { it.second == null }.map { it.first }.toSet()
        )
    }
}

internal fun interface CatalogHttp {
    suspend fun request(url: String, authorization: String?, form: Map<String, String>?): JSONObject
}

private fun encoded(values: Map<String, String>) = values.entries.joinToString("&") {
    URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
}

internal object HttpsCatalogHttp : CatalogHttp {
    override suspend fun request(url: String, authorization: String?, form: Map<String, String>?): JSONObject =
        withContext(Dispatchers.IO) {
            val address = URL(url)
            require(address.protocol == "https")
            val connection = address.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Accept", "application/json")
                authorization?.let { connection.setRequestProperty("Authorization", it) }
                if (form != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    connection.outputStream.use { it.write(encoded(form).toByteArray(Charsets.UTF_8)) }
                }
                val status = connection.responseCode
                if (status !in 200..299) throw IOException("Catalog HTTP $status")
                JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            } catch (_: IOException) {
                // Do not expose credentials embedded in requests via exception messages.
                throw IOException("Catalog request failed")
            } finally { connection.disconnect() }
        }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.string(key: String): String? =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

internal class YandexMusicCatalog(
    private val oauthToken: String? = null,
    private val http: CatalogHttp = HttpsCatalogHttp
) : MusicCatalog {
    override val provider = ProviderId.YANDEX

    override suspend fun search(query: String): List<MusicCatalogEntry> {
        val params = encoded(mapOf("text" to query, "type" to "track", "page" to "0"))
        val json = http.request(
            "https://api.music.yandex.net/search?$params",
            oauthToken?.let { "OAuth $it" }, null
        )
        val rows = json.optJSONObject("result")?.optJSONObject("tracks")?.optJSONArray("results")
            ?: throw IOException("Yandex catalog response unavailable")
        return rows.objects().mapNotNull { row ->
            val id = row.string("id") ?: return@mapNotNull null
            val title = row.string("title") ?: return@mapNotNull null
            val artists = row.optJSONArray("artists").objects().mapNotNull { it.string("name") }
            val album = row.optJSONArray("albums")?.optJSONObject(0)
            val cover = row.string("coverUri") ?: album?.string("coverUri")
            val artwork = cover?.replace("%%", "400x400")?.let {
                if (it.startsWith("https://")) it else if ("://" !in it) "https://" + it.trimStart('/') else null
            }
            MusicCatalogEntry(
                CatalogRecording(ProviderTrackRef(provider, id), title, artists,
                    row.optLong("durationMs", 0), row.string("version")),
                album?.string("title").orEmpty(), artwork,
                "https://music.yandex.ru/track/" + URLEncoder.encode(id, "UTF-8")
            )
        }
    }
}

internal class VkMusicCatalog(
    private val oauthToken: String,
    private val apiVersion: String = "5.199",
    private val http: CatalogHttp = HttpsCatalogHttp
) : MusicCatalog {
    override val provider = ProviderId.VK
    init { require(oauthToken.isNotBlank()) }

    override suspend fun search(query: String): List<MusicCatalogEntry> {
        val json = http.request("https://api.vk.com/method/audio.search", null,
            mapOf("q" to query, "count" to "50", "v" to apiVersion, "access_token" to oauthToken))
        if (json.has("error")) throw IOException("VK audio catalog denied the request")
        val rows = json.optJSONObject("response")?.optJSONArray("items")
            ?: throw IOException("VK catalog response unavailable")
        return rows.objects().mapNotNull { row ->
            val owner = row.string("owner_id") ?: return@mapNotNull null
            val id = row.string("id") ?: return@mapNotNull null
            val title = row.string("title") ?: return@mapNotNull null
            val artist = row.string("artist")
            val album = row.optJSONObject("album")
            val cover = album?.optJSONObject("thumb")
            MusicCatalogEntry(
                CatalogRecording(ProviderTrackRef(provider, "${owner}_${id}"), title,
                    listOfNotNull(artist), row.optLong("duration", 0) * 1000,
                    row.string("subtitle")),
                album?.string("title").orEmpty(),
                cover?.string("photo_600") ?: cover?.string("photo_300")
            )
        }
    }
}

/** YouTube Data API music-category search, not a direct YouTube Music audio client. */
internal class YouTubeMusicCatalog(
    private val apiKey: String,
    private val http: CatalogHttp = HttpsCatalogHttp
) : MusicCatalog {
    override val provider = ProviderId.YOUTUBE
    init { require(apiKey.isNotBlank()) }

    override suspend fun search(query: String): List<MusicCatalogEntry> {
        val base = "https://www.googleapis.com/youtube/v3/"
        val searchParams = encoded(mapOf("part" to "snippet", "type" to "video",
            "videoCategoryId" to "10", "maxResults" to "25", "q" to query, "key" to apiKey))
        val search = http.request(base + "search?" + searchParams, null, null)
        val rows = search.optJSONArray("items")?.objects()
            ?: throw IOException("YouTube search response unavailable")
        val ids = rows.mapNotNull { it.optJSONObject("id")?.string("videoId") }.distinct()
        if (ids.isEmpty()) return emptyList()
        val detailParams = encoded(mapOf("part" to "snippet,contentDetails",
            "id" to ids.joinToString(","), "key" to apiKey))
        val details = http.request(base + "videos?" + detailParams, null, null)
        val videos = details.optJSONArray("items")?.objects()
            ?: throw IOException("YouTube video details unavailable")
        val byId = videos.associateBy { it.string("id") }
        return ids.mapNotNull { id ->
            val row = byId[id] ?: return@mapNotNull null
            val snippet = row.optJSONObject("snippet") ?: return@mapNotNull null
            val title = snippet.string("title") ?: return@mapNotNull null
            val duration = row.optJSONObject("contentDetails")?.string("duration")
                ?.let { runCatching { Duration.parse(it).toMillis() }.getOrDefault(0) } ?: 0
            val thumbnails = snippet.optJSONObject("thumbnails")
            // Channel title is uploader metadata, not necessarily the actual artist.
            MusicCatalogEntry(
                CatalogRecording(ProviderTrackRef(provider, id), title, emptyList(), duration),
                artwork = thumbnails?.optJSONObject("high")?.string("url")
                    ?: thumbnails?.optJSONObject("default")?.string("url"),
                pageUrl = "https://www.youtube.com/watch?v=" + URLEncoder.encode(id, "UTF-8")
            )
        }
    }
}
