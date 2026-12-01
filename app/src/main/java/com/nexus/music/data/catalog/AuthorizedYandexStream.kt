package com.nexus.music.data.catalog

import org.json.JSONObject
import java.net.URI
import androidx.media3.common.MimeTypes

internal data class AuthorizedStream(val url: String, val mimeType: String, val bitrate: Int)

/** Accept only direct full media explicitly supplied by the authorized API.
 * No signing, conversion of metadata URLs or substitution of another source. */
internal object AuthorizedYandexStream {
    fun select(response: JSONObject): AuthorizedStream? {
        val rows = response.optJSONArray("result") ?: return null
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            if (row.opt("preview") != false || row.opt("direct") != true) return@mapNotNull null
            val url = row.optString("downloadInfoUrl")
            val uri = runCatching { URI(url) }.getOrNull() ?: return@mapNotNull null
            if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return@mapNotNull null
            val path = uri.path.orEmpty().lowercase(java.util.Locale.ROOT)
            val mime = when {
                path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                path.endsWith(".mp3") -> MimeTypes.AUDIO_MPEG
                path.endsWith(".aac") -> MimeTypes.AUDIO_AAC
                path.endsWith(".flac") -> MimeTypes.AUDIO_FLAC
                else -> return@mapNotNull null
            }
            AuthorizedStream(url, mime, row.optInt("bitrateInKbps", 0))
        }.maxByOrNull { it.bitrate }
    }
}
