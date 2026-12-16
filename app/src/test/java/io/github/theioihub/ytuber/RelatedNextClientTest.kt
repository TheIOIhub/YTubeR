package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.RelatedNextClient
import io.github.theioihub.ytuber.api.obj.StreamItem
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelatedNextClientTest {

    private fun lockup(videoId: String, title: String, channel: String, meta: String) = buildJsonObject {
        put("lockupViewModel", buildJsonObject {
            put("contentId", videoId)
            put("contentImage", buildJsonObject {
                put("thumbnailViewModel", buildJsonObject {
                    put("image", buildJsonObject {
                        put("sources", buildJsonArray {
                            add(buildJsonObject { put("url", "https://img/$videoId-168.jpg"); put("width", 168) })
                            add(buildJsonObject { put("url", "https://img/$videoId-336.jpg"); put("width", 336) })
                        })
                    })
                })
            })
            put("metadata", buildJsonObject {
                put("lockupMetadataViewModel", buildJsonObject {
                    put("title", buildJsonObject { put("content", title) })
                    put("metadata", buildJsonObject {
                        put("contentMetadataViewModel", buildJsonObject {
                            put("metadataRows", buildJsonArray {
                                add(buildJsonObject {
                                    put("metadataParts", buildJsonArray {
                                        add(buildJsonObject { put("text", buildJsonObject { put("simpleText", channel) }) })
                                    })
                                })
                                add(buildJsonObject {
                                    put("metadataParts", buildJsonArray {
                                        add(buildJsonObject { put("text", buildJsonObject { put("simpleText", meta) }) })
                                    })
                                })
                            })
                        })
                    })
                })
            })
        })
    }

    private fun continuationItem(token: String) = buildJsonObject {
        put("continuationItemRenderer", buildJsonObject {
            put("continuationEndpoint", buildJsonObject {
                put("continuationCommand", buildJsonObject { put("token", token) })
            })
        })
    }

    private val pageJson = buildJsonObject {
        put("contents", buildJsonObject {
            put("twoColumnWatchNextResults", buildJsonObject {
                put("secondaryResults", buildJsonObject {
                    put("secondaryResults", buildJsonObject {
                        put("results", buildJsonArray {
                            add(lockup("abc12345678", "First Video", "Channel One", "1.2M views"))
                            add(lockup("def87654321", "Second Video", "Channel Two", "345K views"))
                            add(continuationItem("SHORT"))
                            add(continuationItem("LONGLONGTOKEN0123456789"))
                        })
                    })
                })
            })
        })
    }.toString()

    @Test
    fun `parseRelatedNextPage extracts lockup items with best thumbnail and views`() {
        val (items, _) = RelatedNextClient.parseRelatedNextPage(pageJson)
        assertEquals(2, items.size)

        assertEquals("/watch?v=abc12345678", items[0].url)
        assertEquals("First Video", items[0].title)
        assertEquals("https://img/abc12345678-336.jpg", items[0].thumbnail)
        assertEquals("Channel One", items[0].uploaderName)
        assertEquals(1_200_000L, items[0].views)

        assertEquals("Second Video", items[1].title)
        assertEquals(345_000L, items[1].views)
    }

    @Test
    fun `parseRelatedNextPage picks the longest continuation token`() {
        val (_, continuation) = RelatedNextClient.parseRelatedNextPage(pageJson)
        assertEquals("LONGLONGTOKEN0123456789", continuation)
    }

    @Test
    fun `parseRelatedNextPage returns null continuation without continuation items`() {
        val json = buildJsonObject {
            put("contents", buildJsonObject {
                put("items", buildJsonArray {
                    add(lockup("abc12345678", "Only", "Chan", "10 views"))
                })
            })
        }.toString()
        val (items, continuation) = RelatedNextClient.parseRelatedNextPage(json)
        assertEquals(1, items.size)
        assertNull(continuation)
    }

    @Test
    fun `mergeRelated dedupes by video id and excludes the current video`() {
        val existing = listOf(
            StreamItem(url = "/watch?v=aaaaaaaaaaa", title = "A"),
            StreamItem(url = "/watch?v=bbbbbbbbbbb", title = "B")
        )
        val incoming = listOf(
            StreamItem(url = "/watch?v=bbbbbbbbbbb", title = "B again"),
            StreamItem(url = "/watch?v=ccccccccccc", title = "C"),
            StreamItem(url = "/watch?v=currentvideo1", title = "Current")
        )
        val merged = RelatedNextClient.mergeRelated(existing, incoming, currentVideoId = "currentvideo1")
        assertEquals(
            listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc"),
            merged.map { it.url!!.substringAfter("v=") }
        )
    }
}
