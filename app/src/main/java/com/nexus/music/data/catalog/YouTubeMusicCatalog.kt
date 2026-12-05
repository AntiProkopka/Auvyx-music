package com.nexus.music.data.catalog

import com.nexus.music.data.youtube.YouTubeStreams
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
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
    val artwork: String?,
    /** YouTube channel that published the video; the artist page browses this id. */
    val channelId: String? = null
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

    /** Square artwork edge requested from the thumbnail service. */
    private const val ARTWORK_PIXELS = 700
    private val SQUARE_SIZE_PATTERN = Regex("=w\\d+-h\\d+")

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
        return YouTubeVideo(
            videoId = videoId,
            title = title,
            channelTitle = stream.uploaderName?.trim().orEmpty(),
            durationMs = (stream.duration * 1000L).coerceAtLeast(0L),
            artwork = highResolutionArtwork(stream.thumbnails.orEmpty(), videoId),
            channelId = channelIdOf(stream.uploaderUrl)
        )
    }

    /** `…/channel/UC…` and `…/@handle` both identify the uploader; only the first one browses. */
    internal fun channelIdOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val segment = url.trimEnd('/').substringAfterLast('/')
        return segment.takeIf { it.startsWith("UC") && it.length in 24..25 }
    }

    /**
     * The catalogue only exposes 60 px and 120 px square thumbnails, which is why YouTube covers
     * looked far softer than SoundCloud's 500 px art in the full player.
     *
     * Those URLs are `…=w120-h120-s-l90-rj` requests against the original asset, so asking for a
     * bigger square returns the real high-resolution artwork rather than an upscale. 700 px keeps
     * the decoded bitmap around 2 MB, in line with what SoundCloud artwork already costs.
     */
    internal fun highResolutionArtwork(thumbnails: List<Image>, videoId: String): String? {
        val square = thumbnails
            .filter { it.url.startsWith("https://") && SQUARE_SIZE_PATTERN.containsMatchIn(it.url) }
            .maxByOrNull { it.width.coerceAtLeast(0) }
        if (square != null) {
            return square.url.replace(SQUARE_SIZE_PATTERN, "=w$ARTWORK_PIXELS-h$ARTWORK_PIXELS")
        }
        // No square asset on offer: fall back to the standard video still instead of showing nothing.
        return "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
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
