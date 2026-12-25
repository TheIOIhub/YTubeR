package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.LiveChatClient
import io.github.theioihub.ytuber.api.mergeLiveChatMessages
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LiveChatClientTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun `findInitialContinuation extracts reload token from next response`() {
        val next = json(
            """
            {"responseContext": {}, "engagementPanels": [{"liveChatRenderer": {"continuations": [
                {"reloadContinuationData": {"continuation": "RELOAD_TOKEN", "clickTrackingParams": "x"}},
                {"invalidationContinuationData": {"continuation": "INV_TOKEN", "timeoutMs": 10000}}
            ]}}]}
            """.trimIndent()
        )

        val continuation = LiveChatClient.findInitialContinuation(next)

        assertEquals("RELOAD_TOKEN", continuation?.token)
    }

    @Test
    fun `findInitialContinuation returns null without live chat renderer`() {
        assertNull(LiveChatClient.findInitialContinuation(json("""{"contents": {}}""")))
    }

    @Test
    fun `extractContinuation prefers timed over invalidation`() {
        val continuations = json(
            """
            [
                {"invalidationContinuationData": {"continuation": "INV", "timeoutMs": 10000}},
                {"timedContinuationData": {"continuation": "TIMED", "timeoutMs": 5000}}
            ]
            """.trimIndent()
        )

        val continuation = LiveChatClient.extractContinuation(continuations)

        assertEquals("TIMED", continuation?.token)
        assertEquals(5000L, continuation?.timeoutMs)
    }

    @Test
    fun `parseLiveChatPoll reads text and paid messages and skips other actions`() {
        val poll = json(
            """
            {"continuationContents": {"liveChatContinuation": {
                "actions": [
                    {"addChatItemAction": {"item": {"liveChatTextMessageRenderer": {
                        "id": "m1",
                        "authorName": {"simpleText": "@alice"},
                        "message": {"runs": [{"text": "hello "}, {"text": "world"}]},
                        "timestampUsec": "1797284404448617000"
                    }}}},
                    {"addChatItemAction": {"item": {"liveChatPaidMessageRenderer": {
                        "id": "m2",
                        "authorName": {"simpleText": "@bob"},
                        "message": {"runs": [{"text": "thanks"}]},
                        "timestampUsec": "1797284411109309000",
                        "purchaseAmountText": {"simpleText": "€5.00"}
                    }}}},
                    {"addLiveChatTickerItemAction": {"item": {"liveChatTickerItemRenderer": {"id": "t1"}}}},
                    {"markChatItemAsDeletedAction": {"deletedStateMessage": {"runs": [{"text": "deleted"}]}}}
                ],
                "continuations": [{"invalidationContinuationData": {"continuation": "NEXT", "timeoutMs": 10000}}]
            }}}
            """.trimIndent()
        )

        val result = LiveChatClient.parseLiveChatPoll(poll)

        assertEquals(listOf("m1", "m2"), result.messages.map { it.id })
        assertEquals("@alice", result.messages[0].author)
        assertEquals("hello world", result.messages[0].text)
        assertEquals(false, result.messages[0].isPaid)
        assertEquals(true, result.messages[1].isPaid)
        assertEquals("NEXT", result.continuation?.token)
        assertEquals(10000L, result.continuation?.timeoutMs)
    }

    @Test
    fun `parseLiveChatPoll renders emoji runs via their shortcut`() {
        val poll = json(
            """
            {"continuationContents": {"liveChatContinuation": {"actions": [
                {"addChatItemAction": {"item": {"liveChatTextMessageRenderer": {
                    "id": "m1",
                    "authorName": {"simpleText": "@alice"},
                    "message": {"runs": [{"text": "hi "}, {"emoji": {"shortcuts": [":grinning_face:"]}}]},
                    "timestampUsec": "1797284404448617000"
                }}}}
            ]}}}
            """.trimIndent()
        )

        val result = LiveChatClient.parseLiveChatPoll(poll)

        assertEquals("hi :grinning_face:", result.messages.single().text)
    }

    @Test
    fun `mergeLiveChatMessages dedupes by id keeping the newest tail`() {
        val existing = listOf(
            io.github.theioihub.ytuber.api.LiveChatMessage("1", "@a", "one", 1),
            io.github.theioihub.ytuber.api.LiveChatMessage("2", "@b", "two", 2)
        )
        val incoming = listOf(
            io.github.theioihub.ytuber.api.LiveChatMessage("2", "@b", "two", 2),
            io.github.theioihub.ytuber.api.LiveChatMessage("3", "@c", "three", 3)
        )

        val merged = mergeLiveChatMessages(existing, incoming, maxSize = 2)

        assertEquals(listOf("2", "3"), merged.map { it.id })
        assertTrue(mergeLiveChatMessages(existing, emptyList()).size == 2)
    }

    @Test
    fun `findChannelId reads videoOwnerRenderer browseId`() {
        val next = json(
            """
            {"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[
              {"videoSecondaryInfoRenderer":{"owner":{"videoOwnerRenderer":{
                "title":{"runs":[{"text":"Channel"}]},
                "navigationEndpoint":{"browseEndpoint":{"browseId":"UC123"}}
              }}}}
            ]}}}}}
            """.trimIndent()
        )
        assertEquals("UC123", LiveChatClient.findChannelId(next))
    }

    @Test
    fun `findChannelId returns null when missing`() {
        assertNull(LiveChatClient.findChannelId(json("""{"contents":{}}""")))
    }

    @Test
    fun `throwIfInnertubeError throws on top-level error object`() {
        val response = json(
            """
            {"error":{"code":403,"message":"Attempted to send an invalid parameter.","status":"INVALID_ARGUMENT"}}
            """.trimIndent()
        )

        val ex = runCatching { LiveChatClient.throwIfInnertubeError(response, "Send failed") }
            .exceptionOrNull() as? IOException

        assertEquals("Send failed (403): Attempted to send an invalid parameter.", ex?.message)
    }

    @Test
    fun `throwIfInnertubeError does nothing for success response`() {
        LiveChatClient.throwIfInnertubeError(json("""{"actions":[]}"""), "Send failed")
        LiveChatClient.throwIfInnertubeError(json("""{"responseContext":{}}"""), "Send failed")
    }

    @Test
    fun `throwIfInnertubeError handles string error value`() {
        val ex = runCatching {
            LiveChatClient.throwIfInnertubeError(json("""{"error":"bad request"}"""), "Send failed")
        }.exceptionOrNull() as? IOException

        assertEquals("Send failed: bad request", ex?.message)
    }
}
