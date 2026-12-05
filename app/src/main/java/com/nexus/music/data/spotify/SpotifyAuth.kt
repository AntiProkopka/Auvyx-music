package com.nexus.music.data.spotify

/**
 * Holds the Spotify access token for the catalogue.
 *
 * The token comes from the user's own Spotify sign-in (PKCE). It is kept in memory only: it is a
 * short-lived credential and is not needed for playback, because audio comes from YouTube Music.
 */
internal object SpotifyAuth {
    @Volatile
    var token: String? = null

    val isSignedIn: Boolean get() = !token.isNullOrBlank()
}
