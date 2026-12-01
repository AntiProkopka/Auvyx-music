package com.nexus.music

import com.nexus.music.data.catalog.*
import org.junit.Assert.*
import org.junit.Test

class ProviderAccessTest {
    private val youtube = ProviderTrackRef(ProviderId.YOUTUBE, "video")
    private val spotify = ProviderTrackRef(ProviderId.SPOTIFY, "track")
    private val authorizedNative = ProviderAccess(youtube, youtube, PlaybackRoute.NATIVE_AUDIO,
        authorized = true, fullPlaybackVerified = true, processingAllowed = true,
        crossfadeAllowed = true, offlineAllowed = true)

    @Test fun metadataAndPreviewNeverCountAsFullNativePlayback() {
        for (route in listOf(PlaybackRoute.NONE, PlaybackRoute.PREVIEW, PlaybackRoute.EXTERNAL_PLAYER)) {
            val result = authorizedNative.copy(route = route)
            assertFalse(result.canQueueNative)
            assertFalse(result.directNativeProviderVerified)
            assertFalse(result.canProcessAudio)
            assertFalse(result.canCrossfade)
            assertFalse(result.canSaveOffline)
        }
    }

    @Test fun requiresAuthorizationAndObservedFullPlayback() {
        assertFalse(authorizedNative.copy(authorized = false).canQueueNative)
        assertFalse(authorizedNative.copy(fullPlaybackVerified = false).canQueueNative)
        assertFalse(authorizedNative.copy(audio = null).canQueueNative)
    }

    @Test fun alternateAudioRequiresConfirmationAndIsNeverDirectProviderPlayback() {
        val alternate = authorizedNative.copy(audio = spotify)
        assertFalse(alternate.canQueueNative)
        val confirmed = alternate.copy(alternateConfirmed = true)
        assertTrue(confirmed.canQueueNative)
        assertFalse(confirmed.directNativeProviderVerified)
    }

    @Test fun permissionForPlaybackDoesNotImplyPermissionForEffectsOrDownloads() {
        val playbackOnly = authorizedNative.copy(processingAllowed = false, offlineAllowed = false)
        assertTrue(playbackOnly.canQueueNative)
        assertTrue(playbackOnly.directNativeProviderVerified)
        assertFalse(playbackOnly.canProcessAudio)
        assertFalse(playbackOnly.canCrossfade)
        assertFalse(playbackOnly.canSaveOffline)
        assertFalse(authorizedNative.copy(crossfadeAllowed = false).canCrossfade)
        assertTrue(authorizedNative.canSaveOffline)
    }
}
