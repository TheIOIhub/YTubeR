package io.github.theioihub.ytuber.api

import androidx.annotation.StringRes
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.obj.Channel
import io.github.theioihub.ytuber.api.obj.ChannelTabResponse
import io.github.theioihub.ytuber.api.obj.CommentsPage
import io.github.theioihub.ytuber.api.obj.DeArrowContent
import io.github.theioihub.ytuber.api.obj.Playlist
import io.github.theioihub.ytuber.api.obj.SearchResult
import io.github.theioihub.ytuber.api.obj.SegmentData
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.api.obj.TrendingResult
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.obj.ChannelIdentifier

interface MediaServiceRepository {
    fun getTrendingCategories(): List<TrendingCategory>

    suspend fun getTrending(region: String, category: TrendingCategory): TrendingResult
    suspend fun getTrendingNextPage(
        region: String,
        category: TrendingCategory,
        nextPage: String
    ): TrendingResult
    suspend fun getStreams(videoId: String): Streams
    suspend fun getComments(videoId: String): CommentsPage
    suspend fun getSegments(
        videoId: String,
        category: List<String>,
        actionType: List<String>? = null
    ): SegmentData

    suspend fun getDeArrowContent(videoId: String): DeArrowContent?
    suspend fun getCommentsNextPage(videoId: String, nextPage: String): CommentsPage
    suspend fun getSearchResults(searchQuery: String, filter: String): SearchResult
    suspend fun getSearchResultsNextPage(
        searchQuery: String,
        filter: String,
        nextPage: String
    ): SearchResult

    suspend fun getSuggestions(query: String): List<String>
    suspend fun getChannel(channel: ChannelIdentifier): Channel
    suspend fun getChannelTab(data: String, nextPage: String? = null): ChannelTabResponse
    suspend fun getChannelNextPage(channelId: String, nextPage: String): Channel
    suspend fun getPlaylist(playlistId: String): Playlist
    suspend fun getPlaylistNextPage(playlistId: String, nextPage: String): Playlist

    companion object {
        val instance: MediaServiceRepository
            get() =  NewPipeMediaServiceRepository()
    }
}

enum class TrendingCategory(@StringRes val titleRes: Int) {
    ALL(R.string.all),
    GAMING(R.string.gaming),
    TRAILERS(R.string.trailers),
    PODCASTS(R.string.podcasts),
    MUSIC(R.string.music),
    LIVE(R.string.live)
}

val DEFAULT_TRENDING_CATEGORY = TrendingCategory.ALL

/** Categories merged client-side for the ALL feed, in rotation order. */
val ALL_TRENDING_CATEGORIES = listOf(
    TrendingCategory.GAMING,
    TrendingCategory.TRAILERS,
    TrendingCategory.PODCASTS,
    TrendingCategory.MUSIC,
    TrendingCategory.LIVE
)

/** Round-robin merge of per-category streams, deduped by video id. */
fun interleaveTrendingStreams(lists: List<List<StreamItem>>): List<StreamItem> {
    val result = mutableListOf<StreamItem>()
    val seen = mutableSetOf<String>()
    var index = 0
    var added = true
    while (added) {
        added = false
        for (list in lists) {
            val item = list.getOrNull(index) ?: continue
            added = true
            if (seen.add(item.url.orEmpty().toID())) result += item
        }
        index++
    }
    return result
}

/**
 * Encodes the ALL-feed paging state (next category index + per-category
 * page tokens) as a single opaque string: `v1|<index>|<token-or-dash>,...`
 * with tokens Base64-url-encoded so separators cannot collide.
 */
fun encodeAllTrendingToken(index: Int, tokens: List<String?>): String {
    val encoder = java.util.Base64.getUrlEncoder()
    val encoded = tokens.joinToString("|") { token ->
        token?.let { encoder.encodeToString(it.toByteArray(Charsets.UTF_8)) } ?: "-"
    }
    return "v1|$index|$encoded"
}

/**
 * Advances the ALL-feed rotation by one non-empty page: starting at
 * [startIndex], categories are tried in rotation order. A failed fetch
 * (null result) preserves that category's token for a later retry; a
 * successful empty page advances past it within the same call. Returns
 * the fetched items and the encoded token for the next call (null when
 * every category is exhausted).
 */
fun advanceAllTrendingRotation(
    startIndex: Int,
    tokens: List<String?>,
    fetch: (Int, String) -> Pair<List<StreamItem>, String?>?
): Pair<List<StreamItem>, String?> {
    val categoryCount = ALL_TRENDING_CATEGORIES.size
    val current = tokens.toMutableList()
    while (current.size < categoryCount) current += null
    val start = ((startIndex % categoryCount) + categoryCount) % categoryCount

    for (step in 0 until categoryCount) {
        val index = (start + step) % categoryCount
        val token = current[index] ?: continue
        val fetched = fetch(index, token) ?: continue
        current[index] = fetched.second
        if (fetched.first.isNotEmpty()) {
            val nextToken = if (current.any { it != null }) {
                encodeAllTrendingToken((index + 1) % categoryCount, current)
            } else {
                null
            }
            return fetched.first to nextToken
        }
    }
    val remainingToken = if (current.any { it != null }) encodeAllTrendingToken(start, current) else null
    return emptyList<StreamItem>() to remainingToken
}

fun decodeAllTrendingToken(token: String): Pair<Int, List<String?>> {
    val parts = token.split("|")
    if (parts.size < 2 || parts[0] != "v1") return 0 to emptyList()
    val index = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val decoder = java.util.Base64.getUrlDecoder()
    val tokens = parts.drop(2).map { segment ->
        if (segment == "-") {
            null
        } else {
            runCatching { String(decoder.decode(segment), Charsets.UTF_8) }.getOrNull()
        }
    }
    return index to tokens
}

/** Extractor kiosk ids per category (note: the general trending kiosk is "Trending", capital T). */
fun TrendingCategory.kioskId(): String = when (this) {
    TrendingCategory.ALL -> "Trending"
    TrendingCategory.GAMING -> "trending_gaming"
    TrendingCategory.TRAILERS -> "trending_movies_and_shows"
    TrendingCategory.PODCASTS -> "trending_podcasts_episodes"
    TrendingCategory.MUSIC -> "trending_music"
    TrendingCategory.LIVE -> "live"
}