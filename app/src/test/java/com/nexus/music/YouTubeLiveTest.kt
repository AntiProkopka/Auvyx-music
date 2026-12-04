package com.nexus.music

import com.nexus.music.data.catalog.YouTubeMusicCatalog
import com.nexus.music.data.catalog.YouTubeStreamKind
import com.nexus.music.data.youtube.YouTubeStreams
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Live checks against the real YouTube Music service. Disabled by default; enable with
 * `AUVYX_LIVE_YT=1`. They are deliberately separate from the offline suite so a machine without
 * access to YouTube never fails the build.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class YouTubeLiveTest {

    private val live = System.getenv("AUVYX_LIVE_YT") == "1"

    @Test fun searchReturnsMusicResultsWithDurationArtworkAndPlayableIdentity() = runBlocking {
        assumeTrue(live)
        val page = YouTubeMusicCatalog.searchVideos("Linkin Park Numb")
        assertTrue("search returned nothing", page.videos.isNotEmpty())
        val hit = page.videos.first { it.title.contains("Numb", ignoreCase = true) }
        assertTrue("duration missing", hit.durationMs > 60_000)
        assertTrue("channel missing", hit.channelTitle.isNotBlank())
        assertEquals("video id must be 11 chars", 11, hit.videoId.length)
        assertNotNull("artwork missing", hit.artwork)
        assertTrue("artwork must be https", hit.artwork!!.startsWith("https://"))
    }

    @Test fun resolvesAFullAudioStreamThatIsReadableDownToTheLastByte() = runBlocking {
        assumeTrue(live)
        val hit = YouTubeMusicCatalog.searchVideos("Linkin Park Numb").videos
            .first { it.title.contains("Numb", ignoreCase = true) }
        val stream = requireNotNull(YouTubeStreams.resolve(hit.videoId)) {
            "stream resolution returned null for ${hit.videoId}"
        }
        assertEquals(YouTubeStreamKind.Full, stream.kind)
        assertTrue("stream url must be https", stream.url.startsWith("https://"))
        assertTrue("stream url must come from the media CDN",
            URL(stream.url).host.endsWith("googlevideo.com"))

        // A 206 on the first and on the last byte range proves the whole object exists,
        // i.e. this is the full track and not a preview fragment.
        val total = totalLength(stream.url)
        assertTrue("unexpected stream size $total", total > 1_000_000)
        assertEquals(206, rangeStatus(stream.url, "bytes=0-65535"))
        assertEquals(206, rangeStatus(stream.url, "bytes=${total - 65536}-"))
    }

    private fun totalLength(url: String): Long {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Range", "bytes=0-0")
            assertEquals(206, connection.responseCode)
            val range = connection.getHeaderField("Content-Range").orEmpty()
            return range.substringAfterLast('/').trim().toLong()
        } finally {
            connection.disconnect()
        }
    }

    private fun rangeStatus(url: String, range: String): Int {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Range", range)
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
