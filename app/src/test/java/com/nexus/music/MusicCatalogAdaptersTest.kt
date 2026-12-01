package com.nexus.music

import com.nexus.music.data.catalog.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class MusicCatalogAdaptersTest {
    @Test fun yandexMapsCatalogWithoutGrantingPlayback() = runBlocking {
        val catalog = YandexMusicCatalog(http = CatalogHttp { url, authorization, form ->
            assertTrue(url.startsWith("https://api.music.yandex.net/search?"))
            assertNull(authorization)
            assertNull(form)
            JSONObject("""{"result":{"tracks":{"results":[
                {"id":12,"title":"Test","durationMs":182000,
                "artists":[{"name":"Artist"}],"albums":[{"title":"Album"}]}
            ]}}}""")
        })
        val entry = catalog.search("Test").single()
        assertEquals(ProviderTrackRef(ProviderId.YANDEX, "12"), entry.recording.ref)
        assertEquals(182000L, entry.recording.durationMs)
        assertEquals(listOf("Artist"), entry.recording.artists)
        assertEquals("Album", entry.album)
        assertFalse(ProviderAccess(entry.recording.ref, null, PlaybackRoute.NONE).canQueueNative)
    }

    @Test fun vkPreservesOwnerAndTrackIdentity() = runBlocking {
        val catalog = VkMusicCatalog("fixture-token", http = CatalogHttp { url, authorization, form ->
            assertEquals("https://api.vk.com/method/audio.search", url)
            assertNull(authorization)
            assertEquals("fixture-token", form?.get("access_token"))
            JSONObject("""{"response":{"items":[
                {"owner_id":-2,"id":5,"title":"Test","artist":"Artist","duration":180}
            ]}}""")
        })
        val entry = catalog.search("Test").single()
        assertEquals("-2_5", entry.recording.ref.id)
        assertEquals(180000L, entry.recording.durationMs)
    }

    @Test fun youtubeReadsDurationWithoutGuessingArtist() = runBlocking {
        var calls = 0
        val catalog = YouTubeDataCatalog("fixture-key", http = CatalogHttp { _, _, _ ->
            calls++
            if (calls == 1) JSONObject("""{"items":[{"id":{"videoId":"example1234"}}]}""")
            else JSONObject("""{"items":[{"id":"example1234","snippet":{"title":"Test","channelTitle":"Uploader"},
                "contentDetails":{"duration":"PT3M5S"}}]}""")
        })
        val entry = catalog.search("Test").single()
        assertEquals(185000L, entry.recording.durationMs)
        assertTrue(entry.recording.artists.isEmpty())
        assertEquals(2, calls)
    }

    @Test fun oneProviderFailureDoesNotDiscardOtherResults() = runBlocking {
        val working = object : MusicCatalog {
            override val provider = ProviderId.YANDEX
            override suspend fun search(query: String) = listOf(
                MusicCatalogEntry(CatalogRecording(ProviderTrackRef(provider, "1"), query, listOf("Artist"), 180000))
            )
        }
        val failing = object : MusicCatalog {
            override val provider = ProviderId.VK
            override suspend fun search(query: String): List<MusicCatalogEntry> = throw IOException("Denied")
        }
        val result = MusicCatalogSearch(listOf(working, failing)).search(" Test ")
        assertEquals("Test", result.tracks[ProviderId.YANDEX]?.single()?.recording?.title)
        assertEquals(setOf(ProviderId.VK), result.failed)
        assertFalse(result.tracks.containsKey(ProviderId.VK))
    }
}
