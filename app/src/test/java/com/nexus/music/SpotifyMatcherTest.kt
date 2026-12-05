package com.nexus.music

import com.nexus.music.data.catalog.NativeCatalog
import com.nexus.music.data.db.SpotifyLink
import com.nexus.music.data.db.hasPlayableSource
import com.nexus.music.data.spotify.MatchCandidate
import com.nexus.music.data.spotify.MatchConfidence
import com.nexus.music.data.spotify.SpotifyCatalog
import com.nexus.music.data.spotify.SpotifyMatcher
import com.nexus.music.data.spotify.TrackVersion
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Offline checks for Spotify matching and for how a confirmed match becomes a playable entry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class SpotifyMatcherTest {

    private fun spotify(
        title: String = "Numb",
        artist: String = "Linkin Park",
        album: String = "Meteora",
        durationMs: Long = 187_520
    ) = SpotifyCatalog.Track(
        id = "spotify-numb",
        title = title,
        artists = listOf(artist),
        album = album,
        durationMs = durationMs,
        coverUrl = "https://i.scdn.co/image/abc",
        isrc = "USWB10300463",
        releaseDate = "2003-03-25"
    )

    private fun candidate(
        title: String,
        channel: String = "Linkin Park - Topic",
        durationMs: Long = 187_520,
        id: String = "video00001"
    ) = MatchCandidate(id, title, channel, durationMs, null)

    @Test fun exactOriginalIsConfirmed() {
        val result = SpotifyMatcher.match(spotify(), listOf(candidate("Numb")))
        assertEquals(MatchConfidence.CONFIRMED, result.confidence)
        assertEquals("video00001", result.best?.videoId)
    }

    @Test fun derivativeRenditionIsNeverSubstitutedForTheOriginal() {
        val candidates = listOf(
            candidate("Numb (Slowed + Reverb)", id = "slowed00001"),
            candidate("Numb (Sped Up)", id = "sped0000001"),
            candidate("Numb (Live at Wembley)", id = "live0000001"),
            candidate("Numb (Instrumental)", id = "instr000001")
        )
        val result = SpotifyMatcher.match(spotify(), candidates)
        assertEquals(MatchConfidence.NONE, result.confidence)
        assertNull(result.best)
    }

    @Test fun aWantedDerivativeIsMatchedToThatDerivativeOnly() {
        val slowed = spotify(title = "Numb - Slowed")
        val result = SpotifyMatcher.match(
            slowed,
            listOf(candidate("Numb"), candidate("Numb (Slowed + Reverb)", id = "slowed00001"))
        )
        assertEquals(MatchConfidence.CONFIRMED, result.confidence)
        assertEquals("slowed00001", result.best?.videoId)
    }

    @Test fun wrongArtistAndWrongDurationAreRejected() {
        val otherArtist = SpotifyMatcher.match(
            spotify(),
            listOf(candidate("Numb", channel = "Some Random Uploads"))
        )
        assertNotEquals(MatchConfidence.CONFIRMED, otherArtist.confidence)

        val tooLong = SpotifyMatcher.match(
            spotify(),
            listOf(candidate("Numb", durationMs = 600_000))
        )
        assertEquals(MatchConfidence.NONE, tooLong.confidence)
    }

    @Test fun twoEquallyGoodRecordingsAreHandedBackToTheUser() {
        val result = SpotifyMatcher.match(
            spotify(),
            listOf(
                candidate("Numb", id = "aaaaaaa0001"),
                candidate("Numb", id = "bbbbbbb0001")
            )
        )
        assertEquals(MatchConfidence.AMBIGUOUS, result.confidence)
        assertTrue(result.candidates.size >= 2)
    }

    @Test fun noCandidatesMeansNoMatch() {
        val result = SpotifyMatcher.match(spotify(), emptyList())
        assertEquals(MatchConfidence.NONE, result.confidence)
        assertTrue(result.reason.isNotBlank())
    }

    @Test fun versionsAreClassifiedConsistently() {
        assertEquals(TrackVersion.ORIGINAL, SpotifyMatcher.classify("Numb"))
        assertEquals(TrackVersion.REMASTERED, SpotifyMatcher.classify("Numb - Remastered 2011"))
        assertEquals(TrackVersion.REMIX, SpotifyMatcher.classify("Numb (Remix)"))
        assertEquals(TrackVersion.SLOWED, SpotifyMatcher.classify("Numb slowed + reverb"))
        assertEquals(TrackVersion.SPEED_UP, SpotifyMatcher.classify("Numb sped up"))
        assertEquals(TrackVersion.LIVE, SpotifyMatcher.classify("Numb - Live"))
        assertEquals(TrackVersion.ACOUSTIC, SpotifyMatcher.classify("Numb Acoustic"))
        assertEquals(TrackVersion.COVER, SpotifyMatcher.classify("Numb cover"))
        assertEquals(TrackVersion.INSTRUMENTAL, SpotifyMatcher.classify("Numb instrumental"))
        assertEquals(TrackVersion.RADIO_EDIT, SpotifyMatcher.classify("Numb - Radio Edit"))
    }

    @Test fun confirmedMatchBecomesASpotifyEntryWhoseAudioIsTheYouTubeVideo() {
        val link = SpotifyLink(
            spotifyId = "spotify-numb",
            youtubeVideoId = "dQw4w9WgXcQ",
            title = "Numb",
            artist = "Linkin Park",
            album = "Meteora",
            durationMs = 187_520,
            artworkUri = "https://i.scdn.co/image/abc",
            confirmedAt = 1L
        )
        val track = NativeCatalog.spotify(link)
        assertEquals("spotify", track.source)
        assertEquals("spotify-numb", track.sourceId)
        // Metadata stays Spotify's, the audio address is the matched YouTube recording.
        assertEquals("auvyx-yt://track/dQw4w9WgXcQ", track.uri)
        assertEquals("Meteora", track.album)
        assertEquals("https://i.scdn.co/image/abc", track.artworkUri)
        assertEquals("https://open.spotify.com/track/spotify-numb", track.sourceUrl)
        assertTrue(track.hasPlayableSource)
    }

    @Test fun aSpotifyEntryWithoutAMatchedVideoIsNotPlayable() {
        val unplayed = NativeCatalog.spotify(
            SpotifyLink(
                spotifyId = "spotify-numb", youtubeVideoId = "", title = "Numb", artist = "Linkin Park",
                album = "Meteora", durationMs = 187_520, artworkUri = null, confirmedAt = 1L
            )
        )
        assertFalse(unplayed.hasPlayableSource)
    }
}
