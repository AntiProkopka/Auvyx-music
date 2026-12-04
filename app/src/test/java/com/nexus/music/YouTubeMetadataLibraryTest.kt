package com.nexus.music

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.room.Room
import com.nexus.music.data.catalog.NativeCatalog
import com.nexus.music.data.catalog.YouTubeStream
import com.nexus.music.data.catalog.YouTubeStreamKind
import com.nexus.music.data.catalog.YouTubeVideo
import com.nexus.music.data.catalog.YOUTUBE_PLAYBACK_UNAVAILABLE
import com.nexus.music.data.db.NexusDatabase
import com.nexus.music.data.db.PlaylistEntity
import com.nexus.music.data.db.PlaylistTrackEntity
import com.nexus.music.data.db.TrackEntity
import com.nexus.music.data.db.hasEnabledSource
import com.nexus.music.data.db.hasPlayableSource
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class YouTubeMetadataLibraryTest {
    private val video = YouTubeVideo(
        videoId = "fixture0001",
        title = "Synthetic song",
        channelTitle = "Synthetic channel",
        durationMs = 194_000,
        artwork = "https://i.ytimg.com/fixture.jpg"
    )

    @Test fun roomPersistsOneYouTubeIdentityWithFavoriteAndPlaylistLinksWithoutHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), NexusDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val local = db.trackDao().insertOrIgnore(localTrack())
            val saved = NativeCatalog.persistYouTube(db, video)
            db.trackDao().toggleFavorite(saved.id)
            val playlist = db.playlistDao().insertPlaylist(PlaylistEntity(name = "Fixture", createdAt = 1))
            db.playlistDao().insertLink(PlaylistTrackEntity(playlistId = playlist, trackId = saved.id, position = 0))

            val duplicate = NativeCatalog.persistYouTube(
                db,
                video.copy(durationMs = 195_000, artwork = "https://yt3.example/abc=w700-h700")
            )
            assertEquals(saved.id, duplicate.id)
            assertEquals(saved.addedAt, duplicate.addedAt)
            assertEquals(195_000L, duplicate.durationMs)
            // Artwork is refreshed on re-persist, so tracks saved before the high-resolution
            // thumbnails existed do not keep the old 120 px image forever.
            assertEquals("https://yt3.example/abc=w700-h700", duplicate.artworkUri)
            assertEquals(local, db.trackDao().getByIds(listOf(local)).single().id)
            assertEquals(1, db.trackDao().getAll().count { it.source == "youtube" })
            assertEquals(listOf(duplicate), db.trackDao().observeFavorites().first())
            assertEquals(listOf(duplicate), db.playlistDao().observeTracks(playlist).first())
            assertEquals(1, db.playlistDao().observePlaylists().first().single().trackCount)
            assertTrue(db.historyDao().observeRecent(5).first().isEmpty())
            assertTrue(duplicate.hasEnabledSource)
            // A YouTube entry is playable as soon as its video id is valid: the signed audio URL
            // is resolved when the player prepares the item, so no stored URL can go stale.
            assertTrue(duplicate.hasPlayableSource)
            assertEquals("auvyx-yt://track/fixture0001", duplicate.uri)
            assertEquals("https://www.youtube.com/watch?v=fixture0001", duplicate.sourceUrl)
            assertEquals("", duplicate.album)
            assertNull(duplicate.artistId)
        } finally {
            db.close()
        }
    }

    @Test fun sourcePolicyPreservesLocalSoundCloudAndResolvesYouTubeByIdentity() {
        val local = localTrack()
        val cloud = local.copy(source = "soundcloud", uri = "auvyx-sc://track/1", sourceId = "1")
        val legacy = NativeCatalog.youtube(video).copy(
            uri = "https://example.test/legacy-preview",
            downloadedPath = "/legacy-download"
        )
        assertTrue(local.hasPlayableSource)
        assertTrue(cloud.hasPlayableSource)
        assertTrue(legacy.hasEnabledSource)
        // A stale stored address no longer decides playability; the video id does.
        assertTrue(legacy.hasPlayableSource)
        assertFalse(legacy.copy(sourceId = "invalid").hasEnabledSource)
        assertFalse(legacy.copy(sourceId = "invalid").hasPlayableSource)
    }

    @Test fun resolverRejectsUnavailablePreviewInsecureAndInvalidIdentifiers() = runBlocking {
        val item = MediaItem.fromUri("auvyx-yt://track/${video.videoId}")
        val unavailable = runCatching { NativeCatalog.resolve(item) }.exceptionOrNull()
        assertTrue(unavailable is IOException)
        assertEquals(YOUTUBE_PLAYBACK_UNAVAILABLE, unavailable?.message)
        val preview = runCatching {
            NativeCatalog.resolve(item) { YouTubeStream("https://provider.example/preview", YouTubeStreamKind.Preview) }
        }.exceptionOrNull()
        assertTrue(preview is IOException)
        val insecure = runCatching {
            NativeCatalog.resolve(item) { YouTubeStream("http://provider.example/full", YouTubeStreamKind.Full) }
        }.exceptionOrNull()
        assertTrue(insecure is IOException)
        val invalid = runCatching {
            NativeCatalog.resolve(MediaItem.fromUri("auvyx-yt://track/invalid")) {
                throw AssertionError("Invalid ID reached the resolver")
            }
        }.exceptionOrNull()
        assertTrue(invalid is IOException)

        val authorized = NativeCatalog.resolve(item) { id ->
            assertEquals(video.videoId, id)
            YouTubeStream("https://provider.example/full", YouTubeStreamKind.Full)
        }
        assertEquals("https://provider.example/full", authorized.localConfiguration?.uri.toString())
        assertEquals(item.mediaId, authorized.mediaId)
    }

    @Test fun lyricsLookupUsesVideoMetadataOnly() = runBlocking {
        val lyrics = NativeCatalog.findYouTubeLyrics(video) { title, creator, durationMs ->
            assertEquals(video.title, title)
            assertEquals(video.channelTitle, creator)
            assertEquals(video.durationMs, durationMs)
            "Synthetic lyrics"
        }
        assertEquals("Synthetic lyrics", lyrics)
    }

    private fun localTrack() = TrackEntity(
        uri = "content://fixture/local", title = "Local song", artist = "Local artist",
        album = "", durationMs = 120_000, addedAt = 1
    )
}
