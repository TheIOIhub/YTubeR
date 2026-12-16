package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.tvauth.parseCommentFeedbackText
import io.github.theioihub.ytuber.api.tvauth.parseCommentPostSucceeded
import io.github.theioihub.ytuber.api.tvauth.parseCreateCommentResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvWriteClientTest {

    @Test
    fun `parseCreateCommentResult returns comment id on success`() {
        val json = """
            {"actionResult": {"status": "STATUS_SUCCEEDED"},
             "actions": [{"addCommentAction": {"comment": {"commentRenderer": {
                "commentId": "Ugw123",
                "contentText": {"simpleText": "test"}
             }}}}]}
        """.trimIndent()

        assertEquals("Ugw123", parseCreateCommentResult(json))
    }

    @Test
    fun `parseCreateCommentResult returns null and feedback on failure`() {
        val json = """
            {"actionResult": {"status": "STATUS_FAILED",
             "feedbackText": {"runs": [{"text": "Comments are turned off"}]}}}
        """.trimIndent()

        assertNull(parseCreateCommentResult(json))
        assertEquals("Comments are turned off", parseCommentFeedbackText(json))
    }

    @Test
    fun `parseCommentPostSucceeded is true even without comment renderer`() {
        val json = """{"actionResult": {"status": "STATUS_SUCCEEDED"}}"""

        assertTrue(parseCommentPostSucceeded(json))
        assertNull(parseCreateCommentResult(json))
    }

    @Test
    fun `parseCommentPostSucceeded is false on failure and garbage`() {
        val failed = """{"actionResult": {"status": "STATUS_FAILED"}}"""
        assertFalse(parseCommentPostSucceeded(failed))
        assertFalse(parseCommentPostSucceeded("not json"))
        assertFalse(parseCommentPostSucceeded("{}"))
    }

    @Test
    fun `parseCommentFeedbackText reads http error message`() {
        val json = """
            {"error": {"code": 400, "message": "Request contains an invalid argument.",
                       "status": "INVALID_ARGUMENT"}}
        """.trimIndent()

        assertEquals("Request contains an invalid argument.", parseCommentFeedbackText(json))
    }

    @Test
    fun `parseCommentFeedbackText reads simpleText feedback`() {
        val json = """
            {"actionResult": {"status": "STATUS_FAILED",
             "feedbackText": {"simpleText": "This comment is too long"}}}
        """.trimIndent()

        assertEquals("This comment is too long", parseCommentFeedbackText(json))
    }

    @Test
    fun `parsers never throw on garbage`() {
        assertNull(parseCreateCommentResult("not json"))
        assertNull(parseCreateCommentResult(""))
        assertNull(parseCommentFeedbackText("{}"))
        assertNull(parseCommentFeedbackText("""{"actionResult": {"feedbackText": {"runs": "oops"}}}"""))
    }
}
