package com.nexus.music

import com.nexus.music.data.catalog.*
import org.junit.Assert.*
import org.junit.Test

class ProviderTrackMatcherTest {
    private val target = CatalogRecording(ProviderTrackRef(ProviderId.YANDEX, "123"),
        "Song", listOf("Artist", "Guest"), 180000, isrc = "USABC2301234")
    private val alternative = target.copy(ref = ProviderTrackRef(ProviderId.SOUNDCLOUD, "456"))

    @Test fun exactIsrcAndMetadataMatches() {
        assertEquals(RecordingMatch.ISRC, TrackMatcher.select(target, listOf(alternative)).match)
        assertEquals(RecordingMatch.METADATA, TrackMatcher.select(target, listOf(alternative.copy(isrc = null))).match)
        assertNotNull(TrackMatcher.select(target, listOf(alternative.copy(title = "  SONG ",
            artists = listOf("guest", "artist")))).recording)
    }

    @Test fun conflictingIdentityNeverMatches() {
        val wrong = listOf(alternative.copy(isrc = "USABC2301235"),
            alternative.copy(title = "Song (Live)"), alternative.copy(version = "Slowed"),
            alternative.copy(artists = listOf("Artist")), alternative.copy(durationMs = 182000),
            alternative.copy(durationMs = 0), target.copy(ref = ProviderTrackRef(ProviderId.YANDEX, "other")))
        wrong.forEach { assertEquals(RecordingMatch.NONE, TrackMatcher.select(target, listOf(it)).match) }
    }

    @Test fun ambiguousResultsAndDuplicateRows() {
        val other = alternative.copy(ref = ProviderTrackRef(ProviderId.VK, "789"))
        assertEquals(RecordingMatch.AMBIGUOUS, TrackMatcher.select(target, listOf(alternative, other)).match)
        assertEquals(alternative, TrackMatcher.select(target, listOf(alternative, alternative)).recording)
        assertEquals(alternative, TrackMatcher.select(target, listOf(alternative, other.copy(isrc = null))).recording)
    }

    @Test fun matchDoesNotAuthorizePlaybackOrMisrepresentSource() {
        val match = TrackMatcher.select(target, listOf(alternative))
        assertFalse(ProviderAccess(target.ref, match.recording?.ref, PlaybackRoute.NATIVE_AUDIO).canQueueNative)
        val confirmed = ProviderAccess(target.ref, alternative.ref, PlaybackRoute.NATIVE_AUDIO,
            authorized = true, fullPlaybackVerified = true, alternateConfirmed = true)
        assertTrue(confirmed.canQueueNative)
        assertFalse(confirmed.directNativeProviderVerified)
        assertFalse(confirmed.canProcessAudio)
    }
}
