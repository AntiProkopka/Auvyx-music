package com.nexus.music

import com.nexus.music.data.catalog.AuthorizedYandexStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class AuthorizedYandexStreamTest {
    @Test fun picksHighestBitrateFullDirectMediaWithoutChangingUrl() {
        val result = AuthorizedYandexStream.select(JSONObject("""
            {"result":[
                {"preview":false,"direct":true,"bitrateInKbps":128,"downloadInfoUrl":"https://example.com/low.mp3"},
                {"preview":false,"direct":true,"bitrateInKbps":320,"downloadInfoUrl":"https://example.com/full.m3u8?signature=test"},
                {"preview":true,"direct":true,"bitrateInKbps":999,"downloadInfoUrl":"https://example.com/preview.mp3"}
            ]}
        """.trimIndent()))
        assertEquals("https://example.com/full.m3u8?signature=test", result?.url)
    }

    @Test fun rejectsPreviewIndirectAndMissingExplicitFlags() {
        assertNull(AuthorizedYandexStream.select(JSONObject("""
            {"result":[
                {"preview":true,"direct":true,"downloadInfoUrl":"https://example.com/preview.mp3"},
                {"preview":false,"direct":false,"downloadInfoUrl":"https://example.com/full.mp3"},
                {"direct":true,"downloadInfoUrl":"https://example.com/full.mp3"},
                {"preview":false,"direct":true,"downloadInfoUrl":"https://example.com/metadata.xml"},
                {"preview":false,"direct":true,"downloadInfoUrl":"http://example.com/full.mp3"}
            ]}
        """.trimIndent())))
    }
}
