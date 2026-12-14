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