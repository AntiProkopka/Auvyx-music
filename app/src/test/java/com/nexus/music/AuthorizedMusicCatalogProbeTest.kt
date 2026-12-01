package com.nexus.music

import com.nexus.music.data.catalog.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.IOException

/**
 * Isolated, opt-in catalog checks for credentials explicitly granted to auvyx.
 * Do not use another application's OAuth client or tokens. These tests are not
 * evidence of permission to stream, process, or download audio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class AuthorizedMusicCatalogProbeTest {
    private fun credential(grant: String, variable: String): String {
        assumeTrue(System.getenv("AUVYX_PROVIDER_PROBE") == "1")
        assumeTrue(System.getenv(grant) == "1")
        val value = System.getenv(variable).orEmpty().trim()
        assumeTrue(value.isNotEmpty())
        return value
    }

    private fun form(values: Map<String, String>): String =
        values.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }

    private fun request(address: String, authorization: String? = null,
                        post: Map<String, String>? = null): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.setRequestProperty("Accept", "application/json")
            authorization?.let { connection.setRequestProperty("Authorization", it) }
            if (post != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(form(post).toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            check(status == 200) { "Authorized catalog request returned HTTP $status" }
            return try {
                JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            } catch (_: org.json.JSONException) {
                error("Catalog returned an invalid JSON object")
            }
        } catch (_: IOException) {
            error("Catalog request failed; verify network and granted access")
        } finally {
            connection.disconnect()
        }
    }

    private fun assertCatalogOnly(provider: ProviderId, id: String) {
        assertTrue(id.isNotBlank())
        val access = ProviderAccess(ProviderTrackRef(provider, id), null, PlaybackRoute.NONE)
        assertFalse(access.canQueueNative)
        assertFalse(access.canProcessAudio)
        assertFalse(access.canSaveOffline)
    }

    @Test fun yandexCatalogWithExplicitGrant() {
        val token = credential("AUVYX_YANDEX_CATALOG_GRANTED", "AUVYX_YANDEX_CATALOG_TOKEN")
        val query = form(mapOf("text" to "music", "type" to "track"))
        val response = request("https://api.music.yandex.net/search?$query", "OAuth $token")
        val rows = response.optJSONObject("result")?.optJSONObject("tracks")?.optJSONArray("results")
            ?: error("Yandex did not return a track catalog; verify partner API access")
        assertTrue("No track results", rows.length() > 0)
        val first = rows.optJSONObject(0) ?: error("Invalid Yandex catalog record")
        assertTrue(first.optString("title").isNotBlank())
        assertCatalogOnly(ProviderId.YANDEX, first.optString("id"))
    }

    @Test fun vkCatalogWithExplicitGrant() {
        val token = credential("AUVYX_VK_AUDIO_GRANTED", "AUVYX_VK_AUDIO_TOKEN")
        val response = request("https://api.vk.com/method/audio.search", post = mapOf(
            "q" to "music", "count" to "5", "v" to "5.199", "access_token" to token
        ))
        check(!response.has("error")) { "VK denied catalog access; verify the granted audio scope" }
        val rows = response.optJSONObject("response")?.optJSONArray("items")
            ?: error("VK did not return a track catalog")
        assertTrue("No track results", rows.length() > 0)
        val first = rows.optJSONObject(0) ?: error("Invalid VK catalog record")
        assertTrue(first.optString("title").isNotBlank())
        val owner = first.optString("owner_id")
        val id = first.optString("id")
        assertTrue(owner.isNotBlank() && id.isNotBlank())
        assertCatalogOnly(ProviderId.VK, "${owner}_${id}")
    }
}
