package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.encodeReelSequenceParams
import io.github.theioihub.ytuber.api.parseReelPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReelShortsFetcherTest {

    // Expected values computed from the protobuf layout (fields 1/5{3}/10)
    // and cross-checked against the live endpoint's accepted encoding.
    @Test
    fun `encodeReelSequenceParams matches known protobuf bytes`() {
        assertEquals("CgtkUXc0dzlXZ1hjUSoCGApQGQ==", encodeReelSequenceParams("dQw4w9WgXcQ", 10, 25))
        assertEquals("KgIYClAZ", encodeReelSequenceParams(null, 10, 25))
        assertEquals("KgIYClAZ", encodeReelSequenceParams("", 10, 25))
        assertEquals("CgtkUXc0dzlXZ1hjUSoCGAU=", encodeReelSequenceParams("dQw4w9WgXcQ", 5, 0))
    }

    @Test
    fun `parseReelPage extracts video ids thumbnails and continuation token`() {
        val json = """
            {
              "entries": [
                {"command": {"reelWatchEndpoint": {
                  "videoId": "abc12345678",
                  "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/abc12345678/frame0.jpg"}]}
                }}},
                {"command": {"reelWatchEndpoint": {"videoId": "def87654321"}}},
                {"command": {}}
              ],
              "continuationEndpoint": {"continuationCommand": {"token": "TOKEN_RAW_NOT_URLENCODED"}}
            }
        """.trimIndent()

        val page = parseReelPage(json)

        assertEquals(listOf("abc12345678", "def87654321"), page.candidates.map { it.videoId })
        assertEquals(
            "https://i.ytimg.com/vi/abc12345678/frame0.jpg",
            page.candidates.first().thumbnailUrl
        )
        assertNull(page.candidates[1].thumbnailUrl)
        assertEquals("TOKEN_RAW_NOT_URLENCODED", page.continuationToken)
    }

    @Test
    fun `parseReelPage returns null token without continuation endpoint`() {
        val page = parseReelPage("""{"entries": []}""")

        assertEquals(emptyList<Any>(), page.candidates)
        assertNull(page.continuationToken)
    }
}
