package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.tvauth.extractContinuation
import io.github.theioihub.ytuber.api.tvauth.parseTvChannelsPage
import io.github.theioihub.ytuber.api.tvauth.parseTvHistoryPage
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fixtures modelled on the live TVHTML5 responses captured 2026-12-16
// (see spikes/android-tv-auth/skeleton.py output): tileRenderer tiles with
// contentId, metadata.tileMetadataRenderer and header thumbnails.
class TvInnertubeParserTest {

    private val channelsJson = """
        {"contents":{"shelfRenderer":{"content":{"horizontalListRenderer":{"items":[
          {"tileRenderer":{
            "header":{"tileHeaderRenderer":{"thumbnail":{"thumbnails":[{"url":"https://img/88.jpg","width":88},{"url":"https://img/176.jpg","width":176}]}}},
            "metadata":{"tileMetadataRenderer":{"title":{"simpleText":"Channel One"},"lines":[]}},
            "onSelectCommand":{"browseEndpoint":{"browseId":"UCaaaaaaaaaaaaaaaaaaaaaa"}},
            "contentId":"UCaaaaaaaaaaaaaaaaaaaaaa"
          }},
          {"tileRenderer":{
            "header":{"tileHeaderRenderer":{"thumbnail":{"thumbnails":[{"url":"https://img/b.jpg"}]}}},
            "metadata":{"tileMetadataRenderer":{"title":{"runs":[{"text":"Channel "},{"text":"Two"}]}}},
            "onSelectCommand":{"browseEndpoint":{"browseId":"UCbbbbbbbbbbbbbbbbbbbbbb"}},
            "contentId":"UCbbbbbbbbbbbbbbbbbbbbbb"
          }}
        ]}}}}}
    """.trimIndent()

    @Test
    fun `parseTvChannelsPage extracts channel ids names avatars`() {
        val page = parseTvChannelsPage(channelsJson)
        assertEquals(2, page.items.size)
        assertEquals("UCaaaaaaaaaaaaaaaaaaaaaa", page.items[0].channelId)
        assertEquals("Channel One", page.items[0].name)
        assertEquals("https://img/176.jpg", page.items[0].avatarUrl)
        // runs-style title and contentId fallback both work
        assertEquals("Channel Two", page.items[1].name)
        assertEquals("UCbbbbbbbbbbbbbbbbbbbbbb", page.items[1].channelId)
        assertNull(page.continuation)
    }

    private fun historyTile(endpoint: String, videoId: String, title: String, uploader: String) = buildJsonObject {
        put("tileRenderer", buildJsonObject {
            put("header", buildJsonObject {
                put("tileHeaderRenderer", buildJsonObject {
                    put("thumbnail", buildJsonObject {
                        put("thumbnails", buildJsonArray {
                            add(buildJsonObject {
                                put("url", "https://img/$videoId.jpg")
                                put("width", 480)
                                put("height", 360)
                            })
                        })
                    })
                })
            })
            put("metadata", buildJsonObject {
                put("tileMetadataRenderer", buildJsonObject {
                    put("title", buildJsonObject { put("simpleText", title) })
                    put("lines", buildJsonArray {
                        add(buildJsonObject {
                            put("lineRenderer", buildJsonObject {
                                put("items", buildJsonArray {
                                    add(buildJsonObject {
                                        put("lineItemRenderer", buildJsonObject {
                                            put("text", buildJsonObject {
                                                put("runs", buildJsonArray { add(buildJsonObject { put("text", uploader) }) })
                                            })
                                        })
                                    })
                                })
                            })
                        })
                        add(buildJsonObject {
                            put("lineRenderer", buildJsonObject {
                                put("items", buildJsonArray {
                                    add(buildJsonObject {
                                        put("lineItemRenderer", buildJsonObject {
                                            put("text", buildJsonObject { put("simpleText", "1M views") })
                                        })
                                    })
                                })
                            })
                        })
                    })
                })
            })
            put("onSelectCommand", buildJsonObject {
                put(endpoint, buildJsonObject { put("videoId", videoId) })
            })
            put("contentId", videoId)
        })
    }.toString()

    private val historyJson = buildJsonObject {
        put("contents", buildJsonObject {
            put("gridRenderer", buildJsonObject {
                put("items", buildJsonArray {
                    // historyTile returns a JSON string; embed it back as an element
                    add(kotlinx.serialization.json.Json.parseToJsonElement(
                        historyTile("reelWatchEndpoint", "short123456", "A short", "Shorts Channel")
                    ))
                    add(kotlinx.serialization.json.Json.parseToJsonElement(
                        historyTile("watchEndpoint", "regular7890", "A regular video", "Regular Channel")
                    ))
                })
                put("continuations", buildJsonArray {
                    add(buildJsonObject {
                        put("nextContinuationData", buildJsonObject {
                            put("continuation", "CONTINUATION_TOKEN_0123456789abcdef")
                        })
                    })
                })
            })
        })
    }.toString()

    @Test
    fun `parseTvHistoryPage extracts entries and marks reel tiles as shorts`() {
        val page = parseTvHistoryPage(historyJson)
        assertEquals(2, page.items.size)

        val short = page.items[0]
        assertEquals("short123456", short.videoId)
        assertEquals("A short", short.title)
        assertEquals("Shorts Channel", short.uploaderName)
        assertEquals("https://img/short123456.jpg", short.thumbnailUrl)
        assertTrue(short.isShort)

        val regular = page.items[1]
        assertEquals("regular7890", regular.videoId)
        assertEquals("A regular video", regular.title)
        assertEquals("Regular Channel", regular.uploaderName)
        assertTrue(!regular.isShort)
    }

    @Test
    fun `parseTvHistoryPage exposes continuation token`() {
        val page = parseTvHistoryPage(historyJson)
        assertEquals("CONTINUATION_TOKEN_0123456789abcdef", page.continuation)
    }

    @Test
    fun `extractContinuation finds continuationCommand tokens and ignores short strings`() {
        val legacy = """{"a":{"continuationCommand":{"token":"LEGACY_TOKEN_0123456789","other":1}}}"""
        assertEquals("LEGACY_TOKEN_0123456789", extractContinuation(legacy))
        // A short "continuation" value (e.g. a UI label key) must not be mistaken for a token.
        assertNull(extractContinuation("""{"continuation":"next"}"""))
        assertNull(extractContinuation("""{"contents":{}}"""))
    }

    @Test
    fun `parsers tolerate pages without tiles`() {
        assertTrue(parseTvChannelsPage("""{"contents":{}}""").items.isEmpty())
        assertTrue(parseTvHistoryPage("""{"contents":{}}""").items.isEmpty())
        assertNull(parseTvHistoryPage("""{"contents":{}}""").continuation)
    }
}
