package io.github.theioihub.ytuber.api

/**
 * Persistent "already shown" memory for the shorts feed, so a short does not
 * repeat across refreshes/sessions within the TTL window. Stored as
 * newline-joined `videoId<TAB>epochMillis` entries (same style as the
 * blocked-channels pref). Pure functions here are unit-tested; prefs access
 * lives in `PreferenceHelper`.
 */

const val SEEN_TTL_MILLIS: Long = 7L * 24 * 60 * 60 * 1000
const val SEEN_CAP = 2000

fun parseSeenEntries(raw: String): Map<String, Long> =
    raw.lineSequence().mapNotNull { line ->
        val parts = line.split("\t", limit = 2)
        val id = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val ts = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        id to ts
    }.toMap()

fun formatSeenEntries(entries: Map<String, Long>): String =
    entries.entries.joinToString("\n") { (id, ts) -> "$id\t$ts" }

/** Drops entries older than [ttlMillis] relative to [nowMillis], then keeps the newest [cap]. */
fun pruneSeenEntries(
    entries: Map<String, Long>,
    nowMillis: Long,
    ttlMillis: Long = SEEN_TTL_MILLIS,
    cap: Int = SEEN_CAP
): Map<String, Long> {
    val fresh = entries.filterValues { nowMillis - it <= ttlMillis }
    if (fresh.size <= cap) return fresh
    return fresh.entries.sortedByDescending { it.value }.take(cap)
        .associate { it.key to it.value }
}

/** Candidates whose id is neither in [seenIds] nor repeated earlier in the list. */
fun unseenCandidates(candidates: List<ReelCandidate>, seenIds: Set<String>): List<ReelCandidate> {
    val taken = seenIds.toMutableSet()
    return candidates.filter { taken.add(it.videoId) }
}
