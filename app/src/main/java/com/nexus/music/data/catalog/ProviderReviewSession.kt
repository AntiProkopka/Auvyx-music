package com.nexus.music.data.catalog

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.nexus.music.BuildConfig
import com.nexus.music.data.db.TrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.net.URI

/** Experimental build only. Credentials are process-local and never persisted. */
internal class ProviderReviewCredentials(
    val youtubeKey: String = "",
    val yandexToken: String = "",
    val vkToken: String = "",
    val vkNativeGranted: Boolean = false,
    val yandexNativeGranted: Boolean = false
)

internal object ProviderReviewSession {
    val credentials = MutableStateFlow(ProviderReviewCredentials())
    private val enabled get() = BuildConfig.APPLICATION_ID.endsWith(".providerreview")
    val canPlayVk: Boolean get() = enabled && credentials.value.let {
        it.vkNativeGranted && it.vkToken.isNotBlank()
    }

    val canPlayYandex: Boolean get() = enabled && credentials.value.let {
        it.yandexNativeGranted && it.yandexToken.isNotBlank()
    }

    fun visibleSources(): List<String> = buildList {
        addAll(listOf("local", "soundcloud", "moment"))
        if (enabled && YouTubeExperiment.available) add("youtube")
        if (canPlayYandex) add("yandex")
        if (canPlayVk) add("vk")
    }

    fun catalogs(config: ProviderReviewCredentials): List<MusicCatalog> = if (!enabled) emptyList() else buildList {
        add(YandexMusicCatalog(config.yandexToken.trim().takeIf { it.isNotEmpty() }))
        if (YouTubeExperiment.available) add(YouTubeExperiment.catalog())
        else if (config.youtubeKey.isNotBlank()) add(YouTubeDataCatalog(config.youtubeKey.trim()))
        if (config.vkToken.isNotBlank()) add(VkMusicCatalog(config.vkToken.trim()))
    }

    fun vkTrack(entry: MusicCatalogEntry): TrackEntity? {
        val record = entry.recording
        if (!canPlayVk || record.ref.provider != ProviderId.VK ||
            !Regex("-?[0-9]+_[0-9]+").matches(record.ref.id) || record.durationMs <= 0) return null
        return TrackEntity(
            uri = "auvyx-vk://track/${record.ref.id}",
            title = record.title, artist = record.artists.joinToString(", "),
            album = entry.album, durationMs = record.durationMs,
            addedAt = System.currentTimeMillis(), artworkUri = entry.artwork,
            source = "vk", sourceId = record.ref.id
        )
    }

    fun nativeTrack(entry: MusicCatalogEntry): TrackEntity? {
        val record = entry.recording
        if (record.ref.provider == ProviderId.VK) return vkTrack(entry)
        if (record.ref.provider == ProviderId.YOUTUBE) {
            if (!enabled || !YouTubeExperiment.available ||
                !Regex("[A-Za-z0-9_-]{11}").matches(record.ref.id) || record.durationMs <= 0) return null
            return TrackEntity(uri = "auvyx-yt://track/${record.ref.id}",
                title = record.title, artist = record.artists.joinToString(", "),
                album = entry.album, durationMs = record.durationMs, addedAt = System.currentTimeMillis(),
                artworkUri = entry.artwork, source = "youtube", sourceId = record.ref.id,
                sourceUrl = entry.pageUrl)
        }
        if (!canPlayYandex || record.ref.provider != ProviderId.YANDEX ||
            !Regex("[0-9]+").matches(record.ref.id) || record.durationMs <= 0) return null
        return TrackEntity(
            uri = "auvyx-yandex://track/${record.ref.id}",
            title = record.title, artist = record.artists.joinToString(", "),
            album = entry.album, durationMs = record.durationMs,
            addedAt = System.currentTimeMillis(), artworkUri = entry.artwork,
            source = "yandex", sourceId = record.ref.id
        )
    }

    suspend fun resolveYandex(item: MediaItem): MediaItem {
        val config = credentials.value
        if (!enabled || !config.yandexNativeGranted || config.yandexToken.isBlank())
            throw IOException("Нет разрешённого доступа к аудио Яндекса")
        val id = item.localConfiguration?.uri?.lastPathSegment.orEmpty()
        if (!Regex("[0-9]+").matches(id)) throw IOException("Некорректный трек Яндекса")
        val response = HttpsCatalogHttp.request(
            "https://api.music.yandex.net/tracks/$id/download-info",
            "OAuth ${config.yandexToken.trim()}", null
        )
        if (credentials.value !== config) throw IOException("Сессия Яндекса изменилась")
        val stream = AuthorizedYandexStream.select(response)
            ?: throw IOException("Яндекс не предоставил прямой URL полной записи")
        return item.buildUpon().setUri(Uri.parse(stream.url)).setMimeType(stream.mimeType).build()
    }

    suspend fun resolveVk(item: MediaItem): MediaItem {
        val config = credentials.value
        if (!enabled || !config.vkNativeGranted || config.vkToken.isBlank())
            throw IOException("Нет разрешённого доступа к аудио VK")
        val id = item.localConfiguration?.uri?.lastPathSegment.orEmpty()
        if (!Regex("-?[0-9]+_[0-9]+").matches(id)) throw IOException("Некорректный трек VK")
        val response = HttpsCatalogHttp.request(
            "https://api.vk.com/method/audio.getById", null,
            mapOf("audios" to id, "v" to "5.199", "access_token" to config.vkToken.trim())
        )
        if (credentials.value !== config) throw IOException("Сессия VK изменилась")
        if (response.has("error")) throw IOException("VK не предоставил доступ к аудио")
        val array = response.optJSONArray("response") ?: response.optJSONObject("response")?.optJSONArray("items")
        val row = array?.optJSONObject(0) ?: throw IOException("VK не вернул аудио")
        if (row.optString("owner_id") + "_" + row.optString("id") != id ||
            row.optLong("duration") <= 0 || row.optBoolean("preview", false) ||
            row.optBoolean("is_preview", false) || row.optBoolean("is_restricted", false) ||
            row.optBoolean("is_blocked", false))
            throw IOException("VK не подтвердил доступность полной записи")
        val url = row.optString("url")
        val parsed = try { URI(url) } catch (_: Exception) { throw IOException("VK не вернул корректный URL") }
        if (parsed.scheme != "https" || parsed.host.isNullOrBlank() || parsed.userInfo != null)
            throw IOException("VK не вернул разрешённый HTTPS-поток")
        // The API-provided stream is used unchanged, without signing or URL transformation.
        val builder = item.buildUpon().setUri(Uri.parse(url))
        if (parsed.path.orEmpty().endsWith(".m3u8", ignoreCase = true))
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        return builder.build()
    }
}
