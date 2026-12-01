package com.nexus.music.data.catalog

/** Experimental provider contract. Not connected to the released player. */
internal enum class ProviderId { LOCAL, SOUNDCLOUD, YOUTUBE, SPOTIFY, YANDEX, VK }
internal data class ProviderTrackRef(val provider: ProviderId, val id: String) {
    init { require(id.isNotBlank()) }
}
internal enum class PlaybackRoute { NONE, PREVIEW, EXTERNAL_PLAYER, NATIVE_AUDIO }

/**
 * Explicit evidence from a provider probe, not inferred from search results,
 * URL availability, an HTTP success code, or a full-duration metadata field.
 * Never persist signed media URLs or credentials in this record.
 */
internal data class ProviderAccess(
    val metadata: ProviderTrackRef,
    val audio: ProviderTrackRef?,
    val route: PlaybackRoute,
    val authorized: Boolean = false,
    val fullPlaybackVerified: Boolean = false,
    val alternateConfirmed: Boolean = false,
    val processingAllowed: Boolean = false,
    val crossfadeAllowed: Boolean = false,
    val offlineAllowed: Boolean = false
) {
    private val sourceConfirmed: Boolean
        get() = audio != null && (audio == metadata || alternateConfirmed)

    val canQueueNative: Boolean
        get() = route == PlaybackRoute.NATIVE_AUDIO && sourceConfirmed &&
            authorized && fullPlaybackVerified

    val directNativeProviderVerified: Boolean
        get() = canQueueNative && audio == metadata

    val canProcessAudio: Boolean
        get() = canQueueNative && processingAllowed

    val canCrossfade: Boolean
        get() = canProcessAudio && crossfadeAllowed

    val canSaveOffline: Boolean
        get() = canQueueNative && offlineAllowed
}
