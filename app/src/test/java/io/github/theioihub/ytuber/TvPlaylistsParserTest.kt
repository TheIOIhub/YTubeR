package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.tvauth.isTvSyncDue
import io.github.theioihub.ytuber.api.tvauth.parseTvPlaylistsPage
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlaylistsParserTest {

    private fun aggregationTile(browseId: String, title: String) = buildJsonObject {
        put("tileRenderer", buildJsonObject {
            put("metadata", buildJsonObject {
                put("tileMetadataRenderer", buildJsonObject {
                    put("title", buildJsonObject { put("simpleText", title) })
                })
            })
            put("onSelectCommand", buildJsonObject {
                put("browseEndpoint", buildJsonObject { put("browseId", browseId) })
            })
            put("contentId", "WL")
        })
    }

    @Test
    fun `parseTvPlaylistsPage extracts VL playlist tiles and skips others`() {
        val json = buildJsonObject {
            put("contents", buildJsonObject {
                put("items", buildJsonArray {
                    add(aggregationTile("VLWL", "Watch later"))
                    add(aggregationTile("VLLL", "Liked videos"))
                    // non-playlist tile must be ignored
                    add(buildJsonObject {
                        put("tileRenderer", buildJsonObject {
                            put("metadata", buildJsonObject {
                                put("tileMetadataRenderer", buildJsonObject {
                                    put("title", buildJsonObject { put("simpleText", "A video") })
                                })
                            })
                            put("contentId", "abc12345678")
                        })
                    })
                })
            })
        }.toString()

        val page = parseTvPlaylistsPage(json)
        assertEquals(listOf("VLWL", "VLLL"), page.items.map { it.browseId })
        assertEquals(listOf("Watch later", "Liked videos"), page.items.map { it.title })
    }

    @Test
    fun `isTvSyncDue throttles to the interval`() {
        assertTrue(isTvSyncDue(lastSyncEpochSec = 0, nowEpochSec = 1000, intervalSec = 900))
        assertFalse(isTvSyncDue(lastSyncEpochSec = 1000, nowEpochSec = 1500, intervalSec = 900))
        assertTrue(isTvSyncDue(lastSyncEpochSec = 1000, nowEpochSec = 1900, intervalSec = 900))
    }
}
