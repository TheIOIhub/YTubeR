package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.ReelCandidate
import io.github.theioihub.ytuber.api.formatSeenEntries
import io.github.theioihub.ytuber.api.parseSeenEntries
import io.github.theioihub.ytuber.api.pruneSeenEntries
import io.github.theioihub.ytuber.api.unseenCandidates
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortsSeenStoreTest {
    private val now = 1_700_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun `parseSeenEntries round-trips through formatSeenEntries`() {
        val entries = mapOf("a1" to 100L, "b2" to 200L)

        assertEquals(entries, parseSeenEntries(formatSeenEntries(entries)))
        assertEquals(emptyMap<String, Long>(), parseSeenEntries(""))
        assertEquals("", formatSeenEntries(emptyMap()))
    }

    @Test
    fun `parseSeenEntries skips malformed lines`() {
        val raw = listOf(
            "good1\t100",
            "no-tab-line",
            "badts\tnotanumber",
            "\t123",
            "",
            "good2\t200"
        ).joinToString("\n")

        assertEquals(mapOf("good1" to 100L, "good2" to 200L), parseSeenEntries(raw))
    }

    @Test
    fun `pruneSeenEntries drops entries older than ttl and keeps boundary`() {
        val ttl = 7 * day
        val entries = mapOf(
            "expired" to now - ttl - 1,
            "boundary" to now - ttl,
            "fresh" to now
        )

        assertEquals(
            mapOf("boundary" to now - ttl, "fresh" to now),
            pruneSeenEntries(entries, now, ttlMillis = ttl)
        )
    }

    @Test
    fun `pruneSeenEntries caps to newest entries`() {
        val entries = (1..5).associate { "v$it" to it.toLong() }

        val pruned = pruneSeenEntries(entries, 100L, ttlMillis = Long.MAX_VALUE / 2, cap = 3)

        assertEquals(mapOf("v3" to 3L, "v4" to 4L, "v5" to 5L), pruned)
    }

    @Test
    fun `unseenCandidates drops seen ids and duplicates preserving order`() {
        val candidates = listOf(
            ReelCandidate("a", null),
            ReelCandidate("b", null),
            ReelCandidate("a", null),
            ReelCandidate("c", null)
        )

        assertEquals(
            listOf("b", "c"),
            unseenCandidates(candidates, seenIds = setOf("a")).map { it.videoId }
        )
        assertEquals(
            listOf("a", "b", "c"),
            unseenCandidates(candidates, emptySet()).map { it.videoId }
        )
    }
}
