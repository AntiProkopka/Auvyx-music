package com.nexus.music.data.catalog

import android.net.Uri
import androidx.media3.common.MediaItem
import com.nexus.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/** Local, opt-in NewPipe evaluation. Never distributed by the review workflow.
 * Only public non-age-restricted recordings with explicitly reusable licences
 * are eligible for native playback. No account impersonation or access workaround. */
internal object YouTubeExperiment {
    val available get() = BuildConfig.APPLICATION_ID.endsWith(".providerreview")
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private val initialized by lazy {
        NewPipe.init(Transport(), Localization("en", "GB"))
        true
    }

    private fun start() { check(available && initialized) }

    fun catalog(): MusicCatalog = object : MusicCatalog {
        override val provider = ProviderId.YOUTUBE
        override suspend fun search(query: String): List<MusicCatalogEntry> = withContext(Dispatchers.IO) {
            try {
                start()
                val extractor = ServiceList.YouTube.getSearchExtractor(
                    query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
                SearchInfo.getInfo(extractor).relatedItems.filterIsInstance<StreamInfoItem>()
                    .mapNotNull { item ->
                        val id = Uri.parse(item.url).getQueryParameter("v")
                            ?: return@mapNotNull null
                        if (!videoId.matches(id) || item.duration <= 0) return@mapNotNull null
                        MusicCatalogEntry(
                            CatalogRecording(ProviderTrackRef(provider, id),
                                item.name, emptyList(), item.duration * 1000),
                            artwork = item.thumbnails.maxByOrNull { it.height }?.url,
                            pageUrl = "https://music.youtube.com/watch?v=$id"
                        )
                    }.distinctBy { it.recording.ref.id }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { throw IOException("YouTube Music catalog unavailable") }
        }
    }

    suspend fun resolve(item: MediaItem): MediaItem = withContext(Dispatchers.IO) {
        try {
            start()
            val id = item.localConfiguration?.uri?.lastPathSegment.orEmpty()
            if (!videoId.matches(id)) throw IOException("Invalid video ID")
            val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
            extractor.fetchPage()
            if (extractor.ageLimit != StreamExtractor.NO_AGE_LIMIT ||
                extractor.privacy != StreamExtractor.Privacy.PUBLIC ||
                extractor.streamType !in setOf(StreamType.VIDEO_STREAM, StreamType.AUDIO_STREAM) ||
                extractor.length <= 0)
                throw IOException("Public unrestricted recording required")
            val licence = extractor.licence.lowercase(java.util.Locale.ROOT)
            if (!licence.startsWith("creative commons attribution"))
                throw IOException("Recording does not explicitly permit reuse")
            val stream = extractor.audioStreams.filter {
                it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                    safeHttps(it.content) && it.format != null
            }.maxByOrNull { it.averageBitrate } ?: throw IOException("No compatible audio")
            item.buildUpon().setUri(Uri.parse(stream.content))
                .setMimeType(stream.format?.mimeType).build()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: IOException) { throw IOException("YouTube: authorized public audio unavailable") }
        catch (_: Exception) { throw IOException("YouTube: extraction failed") }
    }

    private fun safeHttps(value: String): Boolean = try {
        val uri = URI(value)
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
    } catch (_: Exception) { false }

    private class Transport : Downloader() {
        private val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .followSslRedirects(false).build()

        override fun execute(request: Request): Response {
            if (!safeHttps(request.url())) throw IOException("HTTPS required")
            val builder = okhttp3.Request.Builder().url(request.url())
            request.headers().forEach { (name, values) ->
                if (!name.equals("authorization", true) && !name.equals("cookie", true)) {
                    values.forEach { builder.addHeader(name, it) }
                }
            }
            val method = request.httpMethod()
            val bytes = request.dataToSend()
            val body = when {
                bytes != null -> bytes.toRequestBody(null)
                method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody(null)
                else -> null
            }
            client.newCall(builder.method(method, body).build()).execute().use { reply ->
                return Response(reply.code, reply.message, reply.headers.toMultimap(),
                    reply.body?.string().orEmpty(), reply.request.url.toString())
            }
        }
    }
}
