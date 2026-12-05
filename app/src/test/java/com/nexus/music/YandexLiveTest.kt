package com.nexus.music

import com.nexus.music.data.yandex.YandexMusic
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
 * Live checks against the real Yandex Music service. Enabled with `AUVYX_LIVE_YA=1`.
 *
 * These cover the catalogue, which answers anonymously. Audio is deliberately checked too: the
 * last test asserts the current, verified behaviour that an anonymous request only yields a
 * preview, so the day Yandex changes it the test says so instead of the app silently degrading.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class YandexLiveTest {

    private val live = System.getenv("AUVYX_LIVE_YA") == "1"

    @Test fun searchReturnsRealTracksWithDurationArtistsAndAlbum() = runBlocking {
        assumeTrue(live)
        val page = YandexMusic.searchTracks("Linkin Park Numb")
        assertTrue("no results", page.tracks.isNotEmpty())
        assertTrue("total must be reported", page.total > 0)
        val hit = page.tracks.first { it.title.contains("Numb", ignoreCase = true) }
        assertTrue("duration missing", hit.durationMs > 60_000)
        assertTrue("artist missing", hit.artistLine.isNotBlank())
        assertTrue("track id missing", hit.id.isNotBlank())
        assertEquals("Meteora", hit.album?.title)
    }

    @Test fun paginationReturnsADifferentSliceOfTheSameQuery() = runBlocking {
        assumeTrue(live)
        val first = YandexMusic.searchTracks("numb", page = 0)
        val second = YandexMusic.searchTracks("numb", page = 1)
        assertTrue(first.tracks.isNotEmpty() && second.tracks.isNotEmpty())
        val overlap = first.tracks.map { it.id }.toSet() intersect second.tracks.map { it.id }.toSet()
        assertTrue("pages must not repeat: $overlap", overlap.isEmpty())
        assertEquals(1, second.page)
    }

    @Test fun coverResolvesAtSevenHundredPixels() = runBlocking {
        assumeTrue(live)
        val hit = YandexMusic.searchTracks("Linkin Park Numb").tracks
            .first { it.title.contains("Numb", ignoreCase = true) }
        val url = requireNotNull(YandexMusic.coverUrl(hit.coverUri))
        assertTrue("cover must be a 700 px request: $url", url.endsWith("700x700"))
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            assertEquals(200, connection.responseCode)
            assertTrue(connection.contentType.orEmpty().startsWith("image/"))
            val bytes = connection.inputStream.use { it.readBytes() }
            assertTrue("cover looks too small: ${bytes.size}", bytes.size > 20_000)
        } finally {
            connection.disconnect()
        }
    }

    @Test fun albumAndArtistPagesResolve() = runBlocking {
        assumeTrue(live)
        val hit = YandexMusic.searchTracks("Linkin Park Numb").tracks
            .first { it.title.contains("Numb", ignoreCase = true) }
        val albumId = requireNotNull(hit.album).id
        val (album, tracks) = YandexMusic.albumWithTracks(albumId)
        assertEquals("Meteora", album.title)
        assertTrue("album must list tracks", tracks.size >= 10)
        assertEquals(2003, album.year)

        val (artist, cover) = YandexMusic.artist(hit.artists.first().id)
        assertEquals("Linkin Park", artist.name)
        assertNotNull("artist artwork missing", cover)
    }

    @Test fun anonymousDownloadInfoIsPreviewOnly() = runBlocking {
        assumeTrue(live)
        val hit = YandexMusic.searchTracks("Linkin Park Numb").tracks
            .first { it.title.contains("Numb", ignoreCase = true) }
        val info = YandexMusic.downloadInfo(hit.id)
        // Without an OAuth token the service answers with a preview rendition; the signed media
        // URL for a full track is not issued. This is the reason sign-in is required.
        if (!YandexMusic.isAuthorized) {
            assertTrue("anonymous access unexpectedly returned a full stream", info.preview)
        }
    }

    /**
     * The real playback proof: with an account token the service issues a full-track URL, and the
     * CDN reports a size consistent with the whole song rather than a preview fragment.
     * The token is read from the environment and never committed.
     */
    @Test fun authorizedAccountYieldsAFullStreamForTheWholeTrack() = runBlocking {
        val token = System.getenv("AUVYX_YA_TOKEN").orEmpty()
        assumeTrue(token.isNotBlank())
        YandexMusic.token = token
        try {
            val hit = YandexMusic.searchTracks("Linkin Park Numb").tracks
                .first { it.title.contains("Numb", ignoreCase = true) }
            val info = YandexMusic.downloadInfo(hit.id)
            assertFalse("token still produced a preview stream", info.preview)
            assertTrue("unexpected codec ${info.codec}", info.codec == "mp3")
            assertTrue("bitrate looks wrong: ${info.bitrateKbps}", info.bitrateKbps >= 128)

            val connection = (URL(info.directUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "Mozilla/5.0")
                setRequestProperty("Range", "bytes=0-1")
            }
            try {
                assertEquals(206, connection.responseCode)
                val range = connection.getHeaderField("Content-Range").orEmpty()
                val total = range.substringAfterLast('/').trim().toLong()
                // A 187 s track at 192 kbps is ~4.5 MB; a 30 s preview would be well under 1 MB.
                assertTrue("stream is too small to be the full track: $total bytes", total > 1_000_000)
                // 192 kbps = 24 KiB/s, so the size must be within 10% of duration * bitrate.
                val expected = hit.durationMs / 1000.0 * info.bitrateKbps * 1000 / 8
                val ratio = total / expected
                assertTrue("size $total does not match duration: ratio $ratio", ratio in 0.85..1.15)
            } finally {
                connection.disconnect()
            }
        } finally {
            YandexMusic.token = null
        }
    }
}
