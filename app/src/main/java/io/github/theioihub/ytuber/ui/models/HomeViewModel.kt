package io.github.theioihub.ytuber.ui.models

import android.content.Context
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.theioihub.ytuber.api.DEFAULT_TRENDING_CATEGORY
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.api.PlaylistsHelper
import io.github.theioihub.ytuber.api.SubscriptionHelper
import io.github.theioihub.ytuber.api.TrendingCategory
import io.github.theioihub.ytuber.api.nextTrendingOffset
import io.github.theioihub.ytuber.api.unseenTrendingItems
import io.github.theioihub.ytuber.api.obj.Playlists
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.TrendingResult
import io.github.theioihub.ytuber.api.tvauth.TvAuthStore
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.db.DatabaseHelper
import io.github.theioihub.ytuber.db.obj.PlaylistBookmark
import io.github.theioihub.ytuber.enums.WatchHistoryStatus
import io.github.theioihub.ytuber.extensions.runSafely
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.extensions.updateIfChanged
import io.github.theioihub.ytuber.helpers.PlayerHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.repo.FeedRefresh
import io.github.theioihub.ytuber.repo.UserDataRepositoryHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeViewModel : ViewModel() {
    private val hideWatched
        get() = PreferenceHelper.getBoolean(
            PreferenceKeys.HIDE_WATCHED_FROM_FEED,
            false
        )
    private val showUpcoming
        get() = PreferenceHelper.getBoolean(
            PreferenceKeys.SHOW_UPCOMING_IN_FEED,
            true
        )

    val trending: MutableLiveData<Pair<TrendingCategory, TrendsViewModel.TrendingStreams>> =
        MutableLiveData(null)
    val feed: MutableLiveData<List<StreamItem>> = MutableLiveData(null)
    val bookmarks: MutableLiveData<List<PlaylistBookmark>> = MutableLiveData(null)
    val playlists: MutableLiveData<List<Playlists>> = MutableLiveData(null)
    val continueWatching: MutableLiveData<List<StreamItem>> = MutableLiveData(null)
    val isLoading: MutableLiveData<Boolean> = MutableLiveData(true)
    val loadedSuccessfully: MutableLiveData<Boolean> = MutableLiveData(false)

    private val sections get() = listOf(trending, feed, bookmarks, playlists, continueWatching)

    private var loadHomeJob: Job? = null

    // Per-category refresh cursor: each forced refresh advances one page
    // (cycling 0..MAX) instead of re-fetching the identical first page.
    private val trendingOffsets = mutableMapOf<TrendingCategory, Int>()
    private var lastTrendingCategory: TrendingCategory? = null
    private var lastTrendingRegion: String? = null

    fun loadHomeFeed(
        context: Context,
        subscriptionsViewModel: SubscriptionsViewModel,
        visibleItems: Set<String>,
        onUnusualLoadTime: () -> Unit,
        forceRefresh: Boolean = false
    ) {
        isLoading.value = true

        loadHomeJob?.cancel()
        loadHomeJob = viewModelScope.launch {
            val result = async {
                awaitAll(
                    async { if (visibleItems.contains(TRENDING)) loadTrending(context, forceRefresh) },
                    async { if (visibleItems.contains(FEATURED)) loadFeed(subscriptionsViewModel, forceRefresh) },
                    async { if (visibleItems.contains(BOOKMARKS)) loadBookmarks() },
                    async { if (visibleItems.contains(PLAYLISTS)) loadPlaylists() },
                    async { if (visibleItems.contains(WATCHING)) loadVideosToContinueWatching() }
                )
                loadedSuccessfully.value = sections.any { it.value != null }
                isLoading.value = false
            }

            withContext(Dispatchers.IO) {
                delay(UNUSUAL_LOAD_TIME_MS)
                if (result.isActive) {
                    onUnusualLoadTime.invoke()
                }
            }
        }
    }

    private suspend fun loadTrending(context: Context, forceRefresh: Boolean) {
        val region = PreferenceHelper.getTrendingRegion(context)
        val category = PreferenceHelper.getString(
            PreferenceKeys.TRENDING_CATEGORY,
            DEFAULT_TRENDING_CATEGORY.name
        ).let { TrendingCategory.valueOf(it) }

        val changed = category != lastTrendingCategory || region != lastTrendingRegion
        val offset = nextTrendingOffset(
            current = trendingOffsets[category] ?: 0,
            forceRefresh = forceRefresh,
            changed = changed
        )
        trendingOffsets[category] = offset
        lastTrendingCategory = category
        lastTrendingRegion = region

        // With a connected YouTube account, the ALL feed is the account's
        // personalized recommendations (like youtube.com home), paginating
        // for real; pull-to-refresh advances to the next page.
        if (category == TrendingCategory.ALL && TvAuthStore.isConnected()) {
            loadPersonalizedTrending(forceRefresh)?.let { personalized ->
                val streams = if (forceRefresh) personalized.streams.shuffled() else personalized.streams
                trending.updateIfChanged(
                    Pair(
                        category,
                        TrendsViewModel.TrendingStreams(region, streams, personalized.nextPage)
                    )
                )
                return
            }
            // fall through to the trending charts on failure
        }

        val result = withContext(Dispatchers.IO) {
            runCatching { MediaServiceRepository.instance.getTrending(region, category, offset) }
                .onFailure { android.util.Log.e("HomeViewModel", "Failed to load trending ($category)", it) }
                .getOrNull()
        } ?: return

        // Kiosk charts cannot paginate (extractor returns no continuation),
        // so freshness on refresh comes from dropping already-shown videos;
        // when too few unseen remain, wrap around and clear the store.
        val (streams, wrapped) = unseenTrendingItems(
            result.streams,
            PreferenceHelper.getSeenTrendingIds()
        )
        if (wrapped) PreferenceHelper.clearSeenTrending()

        val finalStreams = if (forceRefresh || wrapped) streams.shuffled() else streams

        trending.updateIfChanged(
            Pair(
                category,
                TrendsViewModel.TrendingStreams(region, finalStreams, result.nextPage)
            )
        )
    }

    // Continuation state for the personalized ALL feed (prefixed token).
    private var personalizedNextPage: String? = null
    private var personalizedStarted = false

    private suspend fun loadPersonalizedTrending(forceRefresh: Boolean): TrendingResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val continuation = if (forceRefresh && personalizedStarted) {
                    personalizedNextPage
                } else {
                    null
                }
                var result = MediaServiceRepository.instance.getPersonalizedHomePage(continuation)
                if (result.streams.isEmpty() && continuation != null) {
                    // continuation exhausted: wrap around to the first page
                    result = MediaServiceRepository.instance.getPersonalizedHomePage(null)
                }
                result
            }.onFailure {
                android.util.Log.e("HomeViewModel", "Failed to load personalized home", it)
            }.getOrNull()?.also { result ->
                personalizedStarted = true
                personalizedNextPage = result.nextPage
            }
        }

    /** Records trending videos the home list actually displayed (seen-store). */
    fun recordShownTrending(items: List<StreamItem>) {
        PreferenceHelper.recordSeenTrending(
            items.map { it.url.orEmpty().toID() }
        )
    }

    private suspend fun loadFeed(
        subscriptionsViewModel: SubscriptionsViewModel,
        forceRefresh: Boolean = false
    ) {
        runSafely(
            onSuccess = { videos -> feed.updateIfChanged(videos) },
            ioBlock = { tryLoadFeed(subscriptionsViewModel, forceRefresh) }
        )
    }

    private suspend fun loadBookmarks() {
        runSafely(
            onSuccess = { newBookmarks -> bookmarks.updateIfChanged(newBookmarks) },
            ioBlock = { UserDataRepositoryHelper.userDataRepository.getPlaylistBookmarks() }
        )
    }

    private suspend fun loadPlaylists() {
        runSafely(
            onSuccess = { newPlaylists -> playlists.updateIfChanged(newPlaylists) },
            ioBlock = { PlaylistsHelper.getPlaylists() }
        )
    }

    private suspend fun loadVideosToContinueWatching() {
        if (!PlayerHelper.watchHistoryEnabled) return
        runSafely(
            onSuccess = { videos -> continueWatching.updateIfChanged(videos) },
            ioBlock = ::loadWatchingFromDB
        )
    }

    private suspend fun loadWatchingFromDB(): List<StreamItem> {
        val (videos, _) = runCatching {
            UserDataRepositoryHelper.userDataRepository.getWatchHistory(
                20, null,
                WatchHistoryStatus.ALL
            )
        }.getOrElse { Pair(emptyList(), null) }

        return DatabaseHelper
            .filterUnwatched(videos.map { it.video })
    }

    private suspend fun tryLoadFeed(
        subscriptionsViewModel: SubscriptionsViewModel,
        forceRefresh: Boolean = false
    ): List<StreamItem> {
        // Pull-to-refresh must actually refetch (FeedRefresh.All), not replay
        // the cached feed; otherwise the featured shelf never changes.
        val feed = if (forceRefresh) {
            SubscriptionHelper.getFeed(FeedRefresh.All).also {
                subscriptionsViewModel.videoFeed.postValue(it)
            }
        } else {
            subscriptionsViewModel.videoFeed.value ?: run {
                SubscriptionHelper.getFeed(FeedRefresh.Automatically).also {
                    subscriptionsViewModel.videoFeed.postValue(it)
                }
            }
        }

        return DatabaseHelper.filterByStreamTypeAndWatchPosition(feed, hideWatched, showUpcoming)
    }

    companion object {
        private const val UNUSUAL_LOAD_TIME_MS = 10000L
        private const val FEATURED = "featured"
        private const val WATCHING = "watching"
        private const val TRENDING = "trending"
        private const val BOOKMARKS = "bookmarks"
        private const val PLAYLISTS = "playlists"
    }
}
