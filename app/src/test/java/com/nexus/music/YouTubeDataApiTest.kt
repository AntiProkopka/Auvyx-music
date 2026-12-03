package com.nexus.music

import android.app.Application
import android.net.Uri
import com.nexus.music.data.catalog.YouTubeDataApi
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class YouTubeDataApiTest {
    @Test fun syntheticMusicVideoSearchEncodesQueryAndTokenAndHydratesDurationsInSearchOrder() {
        val requests = mutableListOf<Uri>()
        val search = JSONObject("""
            {"nextPageToken":"next+/=", "items":[
                {"id":{"videoId":"fixture0002"}},
                {"id":{"videoId":"fixture0001"}},
                {"id":{"videoId":"fixture0002"}},
                {"id":{"videoId":"fixture0003"}},
                {"id":{"videoId":"fixture0004"}},
                {"id":{"channelId":"fixture0999"}},
                {"id":{"videoId":"not/valid"}}
            ]}
        """.trimIndent())
        val details = JSONObject("""
            {"items":[
                {"id":"fixture0001","snippet":{"title":"First","categoryId":"10","channelTitle":"Fixture uploader"},
                    "contentDetails":{"duration":"PT1H2M3S"}},
                {"id":"fixture0002","snippet":{"title":"Second","categoryId":"10","channelTitle":"Fixture channel","thumbnails":{
                    "high":{"url":"https://i.ytimg.com/fixture.jpg"},"default":{"url":"https://i.ytimg.com/small.jpg"}}},
                    "contentDetails":{"duration":"PT3M14S"}},
                {"id":"fixture0003","snippet":{"title":"Invalid duration","categoryId":"10"},
                    "contentDetails":{"duration":"invalid"}},
                {"id":"fixture0004","snippet":{"title":"Live video","categoryId":"10","liveBroadcastContent":"live"},
                    "contentDetails":{"duration":"PT1M"}}
            ]}
        """.trimIndent())
        val api = YouTubeDataApi("fixture-key") { request ->
            requests += request
            when (request.path) {
                "/youtube/v3/search" -> if (request.getQueryParameter("pageToken") == null) search
                    else JSONObject("""{"items":[]}""")
                "/youtube/v3/videos" -> details
                else -> error("Unexpected fixture request")
            }
        }

        val page = api.searchVideos("  Музыка & рок  ")
        val (searchRequest, videosRequest) = requests
        assertEquals("https", searchRequest.scheme)
        assertEquals("www.googleapis.com", searchRequest.host)
        assertEquals("fixture-key", searchRequest.getQueryParameter("key"))
        assertEquals("id", searchRequest.getQueryParameter("part"))
        assertEquals("video", searchRequest.getQueryParameter("type"))
        assertEquals("10", searchRequest.getQueryParameter("videoCategoryId"))
        assertEquals("Музыка & рок", searchRequest.getQueryParameter("q"))
        assertEquals("snippet,contentDetails", videosRequest.getQueryParameter("part"))
        assertEquals("fixture0002,fixture0001,fixture0003,fixture0004", videosRequest.getQueryParameter("id"))
        assertEquals(listOf("fixture0002", "fixture0001"), page.videos.map { it.videoId })
        assertEquals(listOf(194_000L, 3_723_000L), page.videos.map { it.durationMs })
        assertEquals("Fixture channel", page.videos.first().channelTitle)
        assertEquals("https://i.ytimg.com/fixture.jpg", page.videos.first().artwork)
        assertEquals("next+/=", page.nextPageToken)

        val next = api.searchVideos("Музыка & рок", page.nextPageToken)
        assertEquals(3, requests.size)
        assertEquals("next+/=", requests.last().getQueryParameter("pageToken"))
        assertNull(next.nextPageToken)
        assertTrue(next.videos.isEmpty())
    }

    @Test fun missingKeyDoesNotMakeAnApiRequest() {
        val api = YouTubeDataApi("") { error("Disabled catalog attempted a request") }
        assertFalse(api.isConfigured)
        assertThrows(IOException::class.java) { api.searchVideos("song") }
    }

    @Test fun syntheticTransportFailureIsNotAnEmptySuccess() {
        val problem = IOException("synthetic API error")
        val api = YouTubeDataApi("fixture-key") { throw problem }
        assertSame(problem, assertThrows(IOException::class.java) { api.searchVideos("song") })
    }
}
