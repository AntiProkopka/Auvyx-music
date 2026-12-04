package com.nexus.music.data.youtube

import com.nexus.music.data.catalog.AuthorizedYouTubeStreamResolver
import com.nexus.music.data.catalog.YouTubeStream
import com.nexus.music.data.catalog.YouTubeStreamKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * Turns a YouTube Music video id into a signed, playable audio URL.
 *
 * Ported from the standalone YouTube Music prototype (`YouTubeMusic-Test`), which is the
 * component that was actually verified against the service: it asks NewPipeExtractor for the
 * full stream list, prefers an AAC (audio/mp4) rendition and falls back to the best available
 * one, and remembers the signed-URL expiry so a stale URL is never handed to the player.
 *
 * Resolution happens once per prepare of a queue entry ([com.nexus.music.playback.CatalogMediaSource]),
 * so a restored queue, a skip and a seek after a long pause all get a freshly signed URL.
 */
internal object YouTubeStreams : AuthorizedYouTubeStreamResolver {

    private const val WATCH_URL = "https://www.youtube.com/watch?v="

    /** Used when the URL carries no `expire` parameter; conservative but never premature. */
    private const val ASSUMED_LIFETIME_MS = 30 * 60_000L

    /** Refresh one minute early so a request cannot start right at expiry. */
    private const val EXPIRY_MARGIN_MS = 60_000L

    private class Cached(val url: String, val mimeType: String?, val validUntil: Long)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    @Volatile
    private var initialized = false

    /** NewPipeExtractor must be initialised once per process, before any search or extraction. */
    fun prepare() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            NewPipe.init(HttpDownloader(), Localization("en", "US"), ContentCountry("US"))
            initialized = true
        }
    }

    override suspend fun resolve(videoId: String): YouTubeStream? = withContext(Dispatchers.IO) {
        prepare()
        cached(videoId)?.let { return@withContext it.toStream() }
        // Single-flight: a queue that starts the same video twice must not resolve it twice.
        val lock = locks.getOrPut(videoId) { Mutex() }
        lock.withLock {
            cached(videoId)?.let { return@withLock it.toStream() }
            val resolved = extract(videoId)
            cache[videoId] = resolved
            resolved.toStream()
        }
    }

    private fun Cached.toStream() = YouTubeStream(url, YouTubeStreamKind.Full, mimeType)

    private fun cached(videoId: String): Cached? {
        val entry = cache[videoId] ?: return null
        if (entry.validUntil > System.currentTimeMillis()) return entry
        cache.remove(videoId)
        return null
    }

    private fun extract(videoId: String): Cached {
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, WATCH_URL + videoId)
        } catch (t: Throwable) {
            throw IOException(describe(t), t)
        }
        val streams = info.audioStreams.orEmpty()
        if (streams.isEmpty()) {
            // The extractor hides per-section failures; surface them instead of "no streams".
            val details = info.errors.orEmpty().joinToString(" | ") { describe(it) }
            throw IOException(
                if (details.isBlank()) "Поток YouTube не содержит аудиодорожек" else details
            )
        }
        val chosen = pick(streams)
        val url = chosen.content
        if (url.isNullOrBlank()) {
            throw IOException("Выбранный аудиопоток YouTube не содержит адреса")
        }
        return Cached(url, chosen.format?.mimeType, expiryOf(url))
    }

    /**
     * Prefers AAC because that is what the prototype reported as stable in ExoPlayer, and the
     * highest available bitrate within the chosen container.
     */
    private fun pick(streams: List<AudioStream>): AudioStream {
        val aac = streams.filter { mimeOf(it).contains("mp4") }
        val pool = aac.ifEmpty { streams }
        return pool.maxByOrNull { it.averageBitrate } ?: pool.first()
    }

    private fun mimeOf(stream: AudioStream): String =
        stream.format?.mimeType.orEmpty().lowercase(Locale.ROOT)

    /** googlevideo URLs carry `expire=<epoch seconds>`; treat a missing one as short-lived. */
    private fun expiryOf(url: String): Long {
        val expire = queryParam(url, "expire")?.toLongOrNull()
            ?: return System.currentTimeMillis() + ASSUMED_LIFETIME_MS
        return expire * 1000L - EXPIRY_MARGIN_MS
    }

    private fun queryParam(url: String, key: String): String? {
        val start = url.indexOf('?')
        if (start < 0) return null
        for (pair in url.substring(start + 1).split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == key) return pair.substring(eq + 1)
        }
        return null
    }

    /** Maps extractor failures onto short, honest, user-facing Russian text. */
    internal fun describe(t: Throwable): String {
        var current: Throwable? = t
        var depth = 0
        while (current != null && depth++ < 6) {
            val message = current.message?.replace('\n', ' ')?.trim().orEmpty()
            when (current.javaClass.simpleName) {
                "SignInConfirmNotBotException" -> return "YouTube требует проверку (бот-защита), повторите позже"
                "YoutubeMusicPremiumContentException" -> return "Трек требует подписку YouTube Music Premium"
                "AgeRestrictedContentException" -> return "Трек с возрастным ограничением"
                "GeographicRestrictionException" -> return "Трек недоступен в этом регионе"
                "PrivateContentException" -> return "Видео закрыто автором"
                "PaidContentException" -> return "Платный контент"
                "ContentNotAvailableException" -> return "Контент недоступен (удалён или заблокирован)"
                "ReCaptchaException" -> return "YouTube ограничил частоту запросов, повторите позже"
                "ContentNotSupportedException" -> return "Контент не поддерживается"
                "ParsingException", "ExtractionException" -> if (message.isNotBlank()) return "Ошибка разбора YouTube: $message"
                else -> Unit
            }
            current = current.cause
        }
        return when (t) {
            is IOException -> "Сеть недоступна: ${t.message ?: "ошибка соединения"}"
            else -> t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
        }
    }

    /**
     * Minimal [Downloader] on top of [HttpURLConnection]: explicit timeouts, transparent gzip,
     * redirect following and HTTP 429 mapped to [ReCaptchaException] as the extractor expects.
     */
    private class HttpDownloader : Downloader() {

        private companion object {
            const val CONNECT_TIMEOUT_MS = 20_000
            const val READ_TIMEOUT_MS = 45_000
            const val USER_AGENT =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"
        }

        override fun execute(request: Request): Response {
            val url = request.url()
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    requestMethod = request.httpMethod()
                }
                request.headers().forEach { (name, values) ->
                    if (name == null) return@forEach
                    // HttpURLConnection owns these; setting them breaks the request.
                    if (name.equals("Host", true) || name.equals("Content-Length", true) ||
                        name.equals("Connection", true) || name.equals("Upgrade", true)
                    ) return@forEach
                    values.forEach { connection.setRequestProperty(name, it) }
                }
                if (connection.getRequestProperty("Accept-Encoding") == null) {
                    connection.setRequestProperty("Accept-Encoding", "gzip")
                }
                if (connection.getRequestProperty("User-Agent") == null) {
                    connection.setRequestProperty("User-Agent", USER_AGENT)
                }
                val body = request.dataToSend()
                if (body != null && body.isNotEmpty() && !request.httpMethod().equals("GET", true)) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.write(body)
                }
                val code = connection.responseCode
                if (code == 429) throw ReCaptchaException("HTTP 429 от ${hostOf(url)}", url)
                val headers = LinkedHashMap<String, List<String>>()
                connection.headerFields.forEach { (key, values) ->
                    if (key != null) headers[key] = ArrayList(values)
                }
                val stream = if (code >= 400) connection.errorStream else connection.inputStream
                val gzipped = connection.contentEncoding?.contains("gzip", true) == true
                val text = String(readAll(stream, gzipped), Charsets.UTF_8)
                val finalUrl = connection.url?.toString() ?: url
                return Response(code, connection.responseMessage, headers, text, finalUrl)
            } finally {
                connection?.disconnect()
            }
        }

        private fun readAll(raw: InputStream?, gzip: Boolean): ByteArray {
            if (raw == null) return ByteArray(0)
            val input = if (gzip) runCatching { GZIPInputStream(raw) }.getOrElse { raw } else raw
            return input.use { stream ->
                val out = ByteArrayOutputStream(16 * 1024)
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        }

        private fun hostOf(url: String): String =
            runCatching { URL(url).host }.getOrDefault("youtube")
    }
}
