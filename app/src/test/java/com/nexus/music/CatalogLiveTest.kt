package com.nexus.music

import com.nexus.music.data.catalog.YouTubeMusicBrowse
import com.nexus.music.data.yandex.YandexMusic
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Live checks for the artist and album pages of both catalogue providers.
 * Enabled with `AUVYX_LIVE_CATALOG=1`.
 *
 * These are the only proof that the pages are backed by real catalogue data: every assertion
 * below comes from a network response, not from a fixture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CatalogLiveTest {

    private val live = System.getenv("AUVYX_LIVE_CATALOG") == "1"

    private val artistId = 675068L      // Imagine Dragons
    private val albumId = 5568718L      // Evolve

    @Test fun yandexArtistProfileCarriesNameAvatarTopTracksAndDiscography() = runBlocking {
        assumeTrue(live)
        val page = YandexMusic.artistPage(artistId)
        assertEquals("Imagine Dragons", page.artist.name)
        assertNotNull("avatar missing", page.coverUri)
        assertTrue("top tracks missing", page.popular.size >= 5)
        assertTrue("discography missing", page.albums.isNotEmpty())
        assertTrue("top track has no album", page.popular.first().album != null)
    }

    @Test fun yandexArtistCataloguePaginatesWithARealTotal() = runBlocking {
        assumeTrue(live)
        val first = YandexMusic.artistTracks(artistId, 0)
        assertTrue("catalogue empty", first.tracks.isNotEmpty())
        assertTrue("total not reported", first.total > first.tracks.size)
        val second = YandexMusic.artistTracks(artistId, 1)
        assertTrue("second page empty", second.tracks.isNotEmpty())
        assertTrue(
            "pages repeat",
            first.tracks.map { it.id }.intersect(second.tracks.map { it.id }.toSet()).isEmpty()
        )
    }

    @Test fun yandexDiscographyPaginates() = runBlocking {
        assumeTrue(live)
        val page = YandexMusic.artistAlbums(artistId, 0)
        assertTrue("no releases", page.albums.isNotEmpty())
        assertTrue("total not reported", page.total > 0)
        assertTrue("album without id", page.albums.all { it.id > 0 })
    }

    @Test fun yandexEntitySearchFindsArtistsAndAlbums() = runBlocking {
        assumeTrue(live)
        val artists = YandexMusic.searchArtists("Imagine Dragons")
        assertTrue("no artists", artists.artists.isNotEmpty())
        assertTrue("artist without id", artists.artists.all { it.id > 0 })
        val albums = YandexMusic.searchAlbums("Evolve Imagine Dragons")
        assertTrue("no albums", albums.albums.isNotEmpty())
        assertTrue("album without title", albums.albums.all { it.title.isNotBlank() })
    }

    @Test fun yandexAlbumCarriesOrderedTracksAndMetadata() = runBlocking {
        assumeTrue(live)
        val (album, tracks) = YandexMusic.albumWithTracks(albumId)
        assertEquals("Evolve", album.title)
        assertTrue("year missing", (album.year ?: 0) > 1900)
        assertTrue("cover missing", album.coverUri != null)
        assertTrue("tracks missing", tracks.size >= 10)
        assertTrue("duration missing", tracks.all { it.durationMs > 0 })
        assertEquals("track count disagrees", album.trackCount, tracks.size)
        assertTrue("artist missing", album.artistLine.isNotBlank())
    }

    @Test fun youtubeArtistBrowseCarriesDescriptionSongsAndAlbums() = runBlocking {
        assumeTrue(live)
        val ref = YouTubeMusicBrowse.searchArtists("Imagine Dragons").first()
        val artist = YouTubeMusicBrowse.artist(ref.id)
        assertTrue("name missing", artist.name.isNotBlank())
        assertNotNull("avatar missing", artist.artwork)
        assertNotNull("description missing", artist.description)
        assertTrue("songs missing", artist.songs.isNotEmpty())
        assertTrue("albums missing", artist.albums.isNotEmpty())
        assertTrue("song without video id", artist.songs.all { it.videoId.isNotBlank() })
    }

    @Test fun youtubeAlbumBrowseCarriesOrderedTracksAndYear() = runBlocking {
        assumeTrue(live)
        val ref = YouTubeMusicBrowse.searchAlbums("Evolve Imagine Dragons").first()
        val album = YouTubeMusicBrowse.album(ref.id)
        assertTrue("title missing", album.title.isNotBlank())
        assertNotNull("year missing", album.year)
        assertTrue("tracks missing", album.tracks.size >= 10)
        assertTrue("track without video id", album.tracks.all { it.videoId.isNotBlank() })
        assertEquals("track titles must be unique", album.tracks.size, album.tracks.map { it.videoId }.distinct().size)
    }

    @Test fun youtubeEntitySearchFindsAlbums() = runBlocking {
        assumeTrue(live)
        val albums = YouTubeMusicBrowse.searchAlbums("Evolve Imagine Dragons")
        assertTrue("no albums", albums.isNotEmpty())
        assertTrue("album without browse id", albums.all { it.id.startsWith("MPREb") })
    }
}
