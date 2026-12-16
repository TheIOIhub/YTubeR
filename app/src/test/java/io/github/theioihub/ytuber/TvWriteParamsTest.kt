package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.tvauth.createCommentParams
import io.github.theioihub.ytuber.api.tvauth.createReplyParams
import io.github.theioihub.ytuber.api.tvauth.liveMessageParams
import io.github.theioihub.ytuber.api.tvauth.liveMessageParamsDoubleEncoded
import io.github.theioihub.ytuber.api.tvauth.liveMessageParamsRaw
import org.junit.Assert.assertEquals
import org.junit.Test

class TvWriteParamsTest {

    @Test
    fun `createCommentParams matches known vector`() {
        assertEquals("EgtqTlFYQUM5SVZSdyoAUAc%3D", createCommentParams("jNQXAC9IVRw"))
    }

    @Test
    fun `createReplyParams matches known vector`() {
        assertEquals(
            "EgtqTlFYQUM5SVZSdyIHVWd3MWFiYyoCCABQBw%3D%3D",
            createReplyParams("jNQXAC9IVRw", "Ugw1abc")
        )
    }

    @Test
    fun `liveMessageParams matches known vector`() {
        assertEquals(
            "CicqJQoWVUMxMjM0NTY3ODkwMTIzNDU2Nzg5MBILak5RWEFDOUlWUncQARgE",
            liveMessageParams("jNQXAC9IVRw", "UC12345678901234567890")
        )
    }

    // The send_message endpoint base64-decodes `params` itself and rejects
    // the URL-encoded form (live spike: HTTP 400 TYPE_BYTES decode failure).
    @Test
    fun `liveMessageParamsRaw is plain base64 without url-encoding`() {
        assertEquals(
            "CikqJwoYVUNzdEV0TjBwZ09tQ2YwMkVkWHNHQ2h3Egs3WVpSc3hWLTVQbxABGAQ=",
            liveMessageParamsRaw("7YZRsxV-5Po", "UCstEtN0pgOmCf02EdXsGChw")
        )
    }

    @Test
    fun `liveMessageParamsDoubleEncoded matches youtubejs encoding`() {
        assertEquals(
            "Q2lrcUp3b1lWVU56ZEVWMFRqQndaMDl0UTJZd01rVmtXSE5IUTJoM0VnczNXVnBTYzNoV0xUVlFieEFCR0FRJTNE",
            liveMessageParamsDoubleEncoded("7YZRsxV-5Po", "UCstEtN0pgOmCf02EdXsGChw")
        )
    }
}
