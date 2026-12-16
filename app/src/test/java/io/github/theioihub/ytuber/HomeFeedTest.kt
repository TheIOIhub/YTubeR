package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.TrendingCategory
import io.github.theioihub.ytuber.api.isSearchBacked
import io.github.theioihub.ytuber.api.trendingSearchQuery
import io.github.theioihub.ytuber.api.tvauth.parseTvHomePage
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedTest {

    private fun homeTile(contentId: String, title: String, durationText: String? = null) = buildJsonObject {
        put("tileRenderer", buildJsonObject {
            put("header", buildJsonObject {
                put("tileHeaderRenderer", buildJsonObject {
                    put("thumbnail", buildJsonObject {
                        put("thumbnails", buildJsonArray {
                            add(buildJsonObject { put("url", "https://img/$contentId.jpg"); put("width", 480) })
                        })
                    })
                    if (durationText != null) {
                        put("thumbnailOverlays", buildJsonArray {
                            add(buildJsonObject {
                                put("thumbnailOverlayTimeStatusRenderer", buildJsonObject {
                                    put("text", buildJsonObject { put("simpleText", durationText) })
                                })
                            })
                        })
                    }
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
                                            put("text", buildJsonObject { put("simpleText", "Some Channel") })
                                        })
                                    })
                                })
                            })
                        })
                    })
                })
            })
            put("contentId", contentId)
        })
    }

    @Test
    fun `parseTvHomePage keeps only video tiles and parses duration`() {
        val json = buildJsonObject {
            put("contents", buildJsonObject {
                put("items", buildJsonArray {
                    add(homeTile("abc12345678", "A Video", "12:34"))
                    // channel tile (UC id) must be skipped
                    add(homeTile("UCaaaaaaaaaaaaaaaaaaaaaa", "A Channel"))
                    add(homeTile("def87654321", "A Short"))
                })
                put("continuations", buildJsonArray {
                    add(buildJsonObject {
                        put("nextContinuationData", buildJsonObject {
                            put("continuation", "HOME_CONTINUATION_TOKEN_0123456789")
                        })
                    })
                })
            })
        }.toString()

        val page = parseTvHomePage(json)
        assertEquals(listOf("abc12345678", "def87654321"), page.items.map { it.videoId })
        assertEquals("A Video", page.items[0].title)
        assertEquals("Some Channel", page.items[0].uploaderName)
        assertEquals(754L, page.items[0].durationSec)
        assertNull(page.items[1].durationSec)
        assertEquals("HOME_CONTINUATION_TOKEN_0123456789", page.continuation)
    }

    @Test
    fun `music category is search-backed with localized queries`() {
        assertTrue(TrendingCategory.MUSIC.isSearchBacked)
        assertEquals("музика", trendingSearchQuery(TrendingCategory.MUSIC, "UA"))
        assertEquals("music", trendingSearchQuery(TrendingCategory.MUSIC, "US"))
    }
}
