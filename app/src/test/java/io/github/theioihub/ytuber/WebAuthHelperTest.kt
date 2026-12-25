package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.webauth.buildLiveChatSendBody
import io.github.theioihub.ytuber.api.webauth.buildSapisidHashHeader
import io.github.theioihub.ytuber.api.webauth.extractSapisid
import io.github.theioihub.ytuber.api.webauth.parseCookieValue
import io.github.theioihub.ytuber.api.webauth.sha1Hex
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAuthHelperTest {
    @Test
    fun `parseCookieValue finds cookie by name`() {
        val header = "SID=abc; SAPISID=token123; HSID=xyz"
        assertEquals("token123", parseCookieValue(header, "SAPISID"))
        assertEquals("abc", parseCookieValue(header, "SID"))
        assertNull(parseCookieValue(header, "MISSING"))
    }

    @Test
    fun `extractSapisid prefers secure 3p then sapisid`() {
        assertEquals("p3", extractSapisid("SAPISID=plain; __Secure-3PAPISID=p3"))
        assertEquals("plain", extractSapisid("SAPISID=plain; SID=x"))
        assertNull(extractSapisid("SID=only"))
    }

    @Test
    fun `sha1Hex hashes known value`() {
        assertEquals("aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d", sha1Hex("hello"))
    }

    @Test
    fun `buildSapisidHashHeader builds expected format`() {
        val header = buildSapisidHashHeader(
            sapisid = "abc",
            origin = "https://www.youtube.com",
            nowEpochSec = 1700000000L
        )
        val expectedHash = sha1Hex("1700000000 abc https://www.youtube.com")
        assertEquals(
            "SAPISIDHASH 1700000000_$expectedHash SAPISID3PHASH 1700000000_$expectedHash SAPISID1PHASH 1700000000_$expectedHash",
            header
        )
    }

    @Test
    fun `buildLiveChatSendBody contains raw params and richMessage`() {
        val context = buildJsonObject { put("client", buildJsonObject { put("clientName", "WEB") }) }
        val body = buildLiveChatSendBody(
            videoId = "tJcpa0ADKbg",
            channelId = "UCsFlSl1C_UL3iDKWeFENa-g",
            messageText = "hello",
            clientMessageId = "cmid-1",
            context = context
        )

        // raw base64 params (not URL-encoded) for this video/channel pair
        assertEquals(
            "CikqJwoYVUNzRmxTbDFDX1VMM2lES1dlRkVOYS1nEgt0SmNwYTBBREtiZxABGAQ=",
            body["params"]?.jsonPrimitive?.content
        )
        assertEquals("cmid-1", body["clientMessageId"]?.jsonPrimitive?.content)
        val text = body["richMessage"]?.jsonObject
            ?.get("textSegments")?.jsonArray?.get(0)?.jsonObject
            ?.get("text")?.jsonPrimitive?.content
        assertEquals("hello", text)
        assertTrue(body["context"] != null)
    }
}
