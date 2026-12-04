package com.nexus.music.data.catalog

import com.nexus.music.data.youtube.YouTubeStreams
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

internal data class YouTubeVideo(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val durationMs: Long,
    val artwork: String?
) {
    init {
        // A missing duration is tolerated: the catalogue does not always report one, and the
        // player learns the real value from the stream. The album stays empty by contract.
        require(isYouTubeVideoId(videoId) && title.isNotBlank() && durationMs >= 0)
    }
}

internal data class YouTubeVideoPage(val videos: List<YouTubeVideo>, val nextPageToken: String?)

private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

internal fun isYouTubeVideoId(id: String?): Boolean = id != null && videoIdPattern.matches(id)

/**
 * YouTube Music catalogue backed by NewPipeExtractor, using the `music_songs` content filter so
 * results come from the real YouTube Music catalogue rather than generic YouTube videos.
 *
 * This replaces the previous YouTube Data API client: it needs no owner-provided API key, and it
 * is the same backend the verified prototype used, so search and playback share one source.
 */
internal object YouTubeMusicCatalog {

    private const val MUSIC_SONGS = "music_songs"
    private const val MAX_REMEMBERED_PAGES = 64

    /**
     * NewPipe's [Page] is a plain data object; instead of serialising it we keep it in memory and
     * hand the UI an opaque token. Search state is ephemeral, so nothing is persisted.
     */
    private val pages = ConcurrentHashMap<String, Page>()

    val isConfigured: Boolean get() = true

    suspend fun searchVideos(query: String, pageToken: String? = null): YouTubeVideoPage =
        withContext(Dispatchers.IO) {
            YouTubeStreams.prepare()
            val service = ServiceList.YouTube
            val handler = service.searchQHFactory.fromQuery(query.trim(), listOf(MUSIC_SONGS), "")

            val items: List<InfoItem>
            val nextPage: Page?
            if (pageToken == null) {
                val info = SearchInfo.getInfo(service, handler)
                items = info.relatedItems.orEmpty()
                nextPage = info.nextPage
            } else {
                val page = pages[pageToken] ?: throw IOException("Страница поиска устарела")
                val more = SearchInfo.getMoreItems(service, handler, page)
                items = more.items.orEmpty()
                nextPage = more.nextPage
            }

            val videos = items.mapNotNull(::toVideo)
            YouTubeVideoPage(videos, nextPage?.let(::remember))
        }

    private fun remember(page: Page): String {
        if (pages.size >= MAX_REMEMBERED_PAGES) pages.clear()
        val token = UUID.randomUUID().toString()
        pages[token] = page
        return token
    }

    private fun toVideo(item: InfoItem): YouTubeVideo? {
        val stream = item as? StreamInfoItem ?: return null
        val videoId = videoIdOf(stream.url) ?: return null
        val title = stream.name?.trim().orEmpty()
        if (title.isEmpty()) return null
        val artwork = stream.thumbnails.orEmpty()
            .lastOrNull { it.url.startsWith("https://") }?.url
        return YouTubeVideo(
            videoId = videoId,
            title = title,
            channelTitle = stream.uploaderName?.trim().orEmpty(),
            durationMs = (stream.duration * 1000L).coerceAtLeast(0L),
            artwork = artwork
        )
    }

    /** Accepts both youtube.com and music.youtube.com watch URLs. */
    internal fun videoIdOf(url: String?): String? {
        if (url == null) return null
        val start = url.indexOf("v=")
        if (start >= 0) {
            val rest = url.substring(start + 2)
            val end = rest.indexOf('&')
            val id = if (end >= 0) rest.substring(0, end) else rest
            return id.takeIf(::isYouTubeVideoId)
        }
        // music.youtube.com/watch?v=… is covered above; be lenient about /shorts/ and youtu.be/.
        val segments = url.substringAfter("://", url).substringAfter('/', "").split('/')
        return segments.lastOrNull()?.substringBefore('?')?.takeIf(::isYouTubeVideoId)
    }
}
