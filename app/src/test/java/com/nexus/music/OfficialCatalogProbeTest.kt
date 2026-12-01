package com.nexus.music

import android.net.Uri
import com.nexus.music.data.catalog.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opt-in metadata probes. No credentials in source or APK, no stream extraction,
 * no impersonation of official clients. Passing these tests proves search only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class OfficialCatalogProbeTest {
    @Test fun youtubeDataApiSearchReturnsMetadataNotAudio() {
        assumeTrue(System.getenv("AUVYX_PROVIDER_PROBE") == "1")
        val key = System.getenv("AUVYX_YOUTUBE_DATA_API_KEY").orEmpty()
        assumeTrue(key.isNotBlank())
        val address = Uri.parse("https://www.googleapis.com/youtube/v3/search").buildUpon()
            .appendQueryParameter("part", "snippet")
            .appendQueryParameter("type", "video")
            .appendQueryParameter("videoCategoryId", "10")
            .appendQueryParameter("maxResults", "5")
            .appendQueryParameter("q", "music")
            .appendQueryParameter("key", key)
            .build().toString()
        val response = try {
            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                val status = connection.responseCode
                check(status == 200) { "YouTube Data API HTTP $status" }
                JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            } finally { connection.disconnect() }
        } catch (_: java.io.IOException) {
            // Do not leak a URL containing an API key through a test stack trace.
            error("YouTube Data API request failed")
        }
        val items = response.getJSONArray("items")
        assertTrue(items.length() > 0)
        val item = items.getJSONObject(0)
        val id = item.getJSONObject("id").getString("videoId")
        assertTrue(item.getJSONObject("snippet").getString("title").isNotBlank())
        val evidence = ProviderAccess(ProviderTrackRef(ProviderId.YOUTUBE, id), null, PlaybackRoute.NONE)
        assertFalse(evidence.canQueueNative)
        assertFalse(evidence.directNativeProviderVerified)
    }

    @Test fun spotifyWebApiSearchReturnsMetadataNotNativeAudio() = runBlocking {
        assumeTrue(System.getenv("AUVYX_PROVIDER_PROBE") == "1")
        val token = System.getenv("AUVYX_SPOTIFY_ACCESS_TOKEN").orEmpty()
        assumeTrue(token.isNotBlank())
        val (items, _) = try {
            SpotifyWebApi.search(token, "music", "track", 0)
        } catch (_: java.io.IOException) {
            error("Spotify Web API search failed; check authorized API access")
        }
        assertTrue(items.isNotEmpty())
        val item = items.first()
        assertTrue(item.title.isNotBlank())
        val evidence = ProviderAccess(ProviderTrackRef(ProviderId.SPOTIFY, item.id), null, PlaybackRoute.NONE)
        assertFalse(evidence.canQueueNative)
        assertFalse(evidence.canProcessAudio)
    }
}
