package com.nexus.music

import androidx.media3.common.MediaItem
import com.nexus.music.data.catalog.NativeCatalog
import com.nexus.music.data.catalog.YouTubeMusicCatalog
import com.nexus.music.data.catalog.YouTubeStream
import com.nexus.music.data.catalog.YouTubeStreamKind
import com.nexus.music.data.catalog.YouTubeVideo
import com.nexus.music.data.catalog.isYouTubeVideoId
import com.nexus.music.data.db.hasPlayableSource
import com.nexus.music.data.youtube.YouTubeStreams
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException

/** Offline checks for the YouTube Music source: identity, mapping and resolver wiring. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class YouTubeSourceTest {

    @Test fun videoIdsAreParsedFromEveryWatchUrlShapeAndJunkIsRejected() {
        assertEquals("dQw4w9WgXcQ", YouTubeMusicCatalog.videoIdOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ",
            YouTubeMusicCatalog.videoIdOf("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVM"))
        assertEquals("dQw4w9WgXcQ", YouTubeMusicCatalog.videoIdOf("https://youtu.be/dQw4w9WgXcQ"))
        assertNull(YouTubeMusicCatalog.videoIdOf("https://www.youtube.com/watch?v=too-short"))
        assertNull(YouTubeMusicCatalog.videoIdOf("https://example.test/nothing"))
        assertNull(YouTubeMusicCatalog.videoIdOf(null))
        assertTrue(isYouTubeVideoId("dQw4w9WgXcQ"))
        assertFalse(isYouTubeVideoId("dQw4w9WgXcQ/../"))
    }

    @Test fun catalogueEntryToleratesUnknownDurationButNotAMissingTitleOrBadId() {
        val unknownDuration = video(durationMs = 0)
        assertEquals(0L, unknownDuration.durationMs)
        assertThrows(IllegalArgumentException::class.java) { video(title = "   ") }
        assertThrows(IllegalArgumentException::class.java) { video(videoId = "bad") }
        assertThrows(IllegalArgumentException::class.java) { video(durationMs = -1) }
    }

    @Test fun catalogueEntryMapsToASharedTrackIdentityWithAnEmptyAlbum() {
        val track = NativeCatalog.youtube(video())
        assertEquals("youtube", track.source)
        assertEquals("dQw4w9WgXcQ", track.sourceId)
        assertEquals("auvyx-yt://track/dQw4w9WgXcQ", track.uri)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", track.sourceUrl)
        // The catalogue does not expose an album: the field must stay empty, never the source name.
        assertEquals("", track.album)
        assertNull(track.artistId)
        assertTrue(track.hasPlayableSource)
    }

    @Test fun resolverOutputCarriesTheContainerHintToThePlayer() = runBlocking {
        val item = MediaItem.fromUri("auvyx-yt://track/dQw4w9WgXcQ")
        val resolved = NativeCatalog.resolve(item) { id ->
            assertEquals("dQw4w9WgXcQ", id)
            YouTubeStream("https://rr1---sn.example.googlevideo.com/a.m4a", YouTubeStreamKind.Full, "audio/mp4")
        }
        assertEquals("https://rr1---sn.example.googlevideo.com/a.m4a",
            resolved.localConfiguration?.uri.toString())
        assertEquals("audio/mp4", resolved.localConfiguration?.mimeType)
        assertEquals(item.mediaId, resolved.mediaId)
    }

    @Test fun aFailedResolutionSurfacesAReadableReasonInsteadOfAnEmptyPlayer() = runBlocking {
        val item = MediaItem.fromUri("auvyx-yt://track/dQw4w9WgXcQ")
        val failure = runCatching {
            NativeCatalog.resolve(item) { throw IOException("Сеть недоступна") }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals("Сеть недоступна", failure?.message)
    }

    @Test fun extractorFailuresAreDescribedHonestlyForTheUser() {
        assertTrue(YouTubeStreams.describe(YoutubeMusicPremiumContentException()).contains("Premium"))
        assertTrue(YouTubeStreams.describe(PrivateContentException("x")).contains("закрыто"))
        assertTrue(YouTubeStreams.describe(ContentNotAvailableException("x")).contains("недоступен"))
        assertTrue(YouTubeStreams.describe(IOException("timeout")).contains("Сеть"))
        // An unknown failure still reports something usable rather than a bare class name.
        assertEquals("unexpected", YouTubeStreams.describe(IllegalStateException("unexpected")))
    }

    @Test fun artworkIsUpgradedFromTheSmallSearchThumbnailToTheSameSquareOriginal() {
        val small = listOf(
            Image("https://yt3.googleusercontent.com/abc=w60-h60-s-l90-rj", 60, 60, Image.ResolutionLevel.LOW),
            Image("https://yt3.googleusercontent.com/abc=w120-h120-s-l90-rj", 120, 120, Image.ResolutionLevel.LOW)
        )
        val upgraded = YouTubeMusicCatalog.highResolutionArtwork(small, "dQw4w9WgXcQ")
        // The biggest offered square wins, then only the requested size changes: the server
        // serves the same original asset, so this is real detail rather than an upscale.
        assertEquals("https://yt3.googleusercontent.com/abc=w700-h700-s-l90-rj", upgraded)
    }

    @Test fun artworkFallsBackToTheVideoStillWhenNoSquareAssetExists() {
        val wide = listOf(
            Image("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg", 1920, 1080, Image.ResolutionLevel.HIGH)
        )
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            YouTubeMusicCatalog.highResolutionArtwork(wide, "dQw4w9WgXcQ"))
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            YouTubeMusicCatalog.highResolutionArtwork(emptyList(), "dQw4w9WgXcQ"))
    }

    private fun video(
        videoId: String = "dQw4w9WgXcQ",
        title: String = "Never Gonna Give You Up",
        channelTitle: String = "Rick Astley",
        durationMs: Long = 213_000,
        artwork: String? = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq.jpg"
    ) = YouTubeVideo(videoId, title, channelTitle, durationMs, artwork)
}
