package com.nexus.music

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.nexus.music.data.catalog.NativeCatalog
import com.nexus.music.data.db.hasPlayableSource
import com.nexus.music.data.yandex.YandexMusic
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Offline checks for the Yandex Music source: identity, cover sizing and resolver wiring. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class YandexSourceTest {

    @Test fun catalogueEntryMapsToASharedTrackIdentity() {
        val track = NativeCatalog.yandex(entry())
        assertEquals("yandex", track.source)
        assertEquals("178529", track.sourceId)
        assertEquals("auvyx-ya://track/178529", track.uri)
        assertEquals("https://music.yandex.ru/track/178529", track.sourceUrl)
        assertEquals("Numb", track.title)
        assertEquals("Linkin Park", track.artist)
        assertEquals("Meteora", track.album)
        assertEquals(187_520L, track.durationMs)
        assertTrue(track.hasPlayableSource)
    }

    @Test fun missingAlbumStaysEmptyInsteadOfFallingBackToTheSourceName() {
        val track = NativeCatalog.yandex(entry(album = null))
        assertEquals("", track.album)
    }

    @Test fun coverIsRequestedAtSevenHundredPixels() {
        assertEquals(
            "https://music-avatars.music.yandex.net/get-music-content/142001/a.a.21940-7/700x700",
            YandexMusic.coverUrl("music-avatars.music.yandex.net/get-music-content/142001/a.a.21940-7/%%")
        )
        assertNull(YandexMusic.coverUrl(null))
        assertNull(YandexMusic.coverUrl("   "))
        // A URI that already carries a size must be respected as-is.
        assertEquals(
            "https://host/path/400x400",
            YandexMusic.coverUrl("host/path/400x400")
        )
    }

    @Test fun resolverOutputIsAppliedAsMp3() = runBlocking {
        val item = MediaItem.fromUri("auvyx-ya://track/178529")
        val resolved = NativeCatalog.resolve(item, yandexResolver = { id ->
            assertEquals("178529", id)
            "https://strm-m9-65.strm.yandex.net/get-mp3/abc"
        })
        assertEquals("https://strm-m9-65.strm.yandex.net/get-mp3/abc",
            resolved.localConfiguration?.uri.toString())
        assertEquals(MimeTypes.AUDIO_MPEG, resolved.localConfiguration?.mimeType)
    }

    @Test fun malformedIdentifiersAndInsecureAddressesAreRejected() = runBlocking {
        val badId = runCatching {
            NativeCatalog.resolve(MediaItem.fromUri("auvyx-ya://track/not-a-number"),
                yandexResolver = { throw AssertionError("invalid id reached the resolver") })
        }.exceptionOrNull()
        assertTrue(badId is IOException)

        val insecure = runCatching {
            NativeCatalog.resolve(MediaItem.fromUri("auvyx-ya://track/178529"),
                yandexResolver = { "http://strm.example/audio.mp3" })
        }.exceptionOrNull()
        assertTrue(insecure is IOException)
    }

    private fun entry(album: YandexMusic.Album? = YandexMusic.Album(
        id = 21940,
        title = "Meteora",
        coverUri = "music-avatars.music.yandex.net/get-music-content/142001/a.a.21940-7/%%",
        year = 2003,
        trackCount = 16
    )) = YandexMusic.Track(
        id = "178529",
        title = "Numb",
        artists = listOf(YandexMusic.Artist(36800, "Linkin Park")),
        album = album,
        durationMs = 187_520,
        coverUri = album?.coverUri,
        available = true
    )
}
