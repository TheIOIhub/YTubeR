package io.github.theioihub.ytuber.ui.fragments

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.DEFAULT_TRENDING_CATEGORY
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.api.filterBlockedChannels
import io.github.theioihub.ytuber.api.TrendingCategory
import io.github.theioihub.ytuber.api.isSearchBacked
import io.github.theioihub.ytuber.api.trendingSearchQuery
import io.github.theioihub.ytuber.api.obj.Playlists
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.constants.PreferenceKeys.HOME_TAB_CONTENT
import io.github.theioihub.ytuber.databinding.FragmentHomeBinding
import io.github.theioihub.ytuber.db.obj.PlaylistBookmark
import io.github.theioihub.ytuber.enums.PlaylistType
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.ui.activities.SettingsActivity
import io.github.theioihub.ytuber.ui.adapters.CarouselPlaylist
import io.github.theioihub.ytuber.ui.adapters.CarouselPlaylistAdapter
import io.github.theioihub.ytuber.ui.adapters.ShortsAdapter
import androidx.recyclerview.widget.GridLayoutManager
import io.github.theioihub.ytuber.ui.adapters.HomeTrendingAdapter
import io.github.theioihub.ytuber.ui.adapters.homeTrendingSpanSize
import io.github.theioihub.ytuber.ui.adapters.VideoCardsAdapter
import io.github.theioihub.ytuber.ui.adapters.buildHomeTrendingItems
import io.github.theioihub.ytuber.ui.models.HomeViewModel
import io.github.theioihub.ytuber.ui.models.ShortsViewModel
import io.github.theioihub.ytuber.ui.models.SubscriptionsViewModel
import io.github.theioihub.ytuber.ui.models.TrendsViewModel
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.carousel.CarouselLayoutManager
import com.google.android.material.carousel.CarouselSnapHelper
import com.google.android.material.carousel.UncontainedCarouselStrategy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


class HomeFragment : Fragment(R.layout.fragment_home) {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val homeViewModel: HomeViewModel by activityViewModels()
    private val sharedShortsViewModel: ShortsViewModel by activityViewModels()
    private val subscriptionsViewModel: SubscriptionsViewModel by activityViewModels()
    private val trendsViewModel: TrendsViewModel by activityViewModels()

    private val trendingAdapter = HomeTrendingAdapter(onShortClick = { openShortsAt(it) })
    private val shortsAdapter = ShortsAdapter(
        itemWidthDp = 88,
        onShortClick = { openShortsAt(it) }
    )
    private val feedAdapter = VideoCardsAdapter(columnWidthDp = 250f)
    private val watchingAdapter = VideoCardsAdapter(columnWidthDp = 250f)
    private val bookmarkAdapter = CarouselPlaylistAdapter(PlaylistType.PUBLIC)
    private val playlistAdapter = CarouselPlaylistAdapter(PlaylistType.PRIVATE)

    private val allTrendingItems = mutableListOf<StreamItem>()
    private var trendingShownCount = 0
    private var trendingNextPage: String? = null
    private var trendingCategory: TrendingCategory? = null
    private var isLoadingMoreTrending = false
    private var trendingSearchNextPage: String? = null
    private var trendingSearchStarted = false
    private var shortsPool: List<StreamItem> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentHomeBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        binding.bookmarksRV.layoutManager = CarouselLayoutManager(UncontainedCarouselStrategy())
        binding.playlistsRV.layoutManager = CarouselLayoutManager(UncontainedCarouselStrategy())

        val bookmarksSnapHelper = CarouselSnapHelper()
        bookmarksSnapHelper.attachToRecyclerView(binding.bookmarksRV)

        val playlistsSnapHelper = CarouselSnapHelper()
        playlistsSnapHelper.attachToRecyclerView(binding.playlistsRV)

        binding.trendingRV.adapter = trendingAdapter
        (binding.trendingRV.layoutManager as? GridLayoutManager)?.let { trendingLayoutManager ->
            trendingLayoutManager.spanSizeLookup =
                object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        homeTrendingSpanSize(
                            trendingAdapter.currentList.getOrNull(position),
                            trendingLayoutManager.spanCount
                        )
                }
        }
        binding.shortsRV.adapter = shortsAdapter
        binding.featuredRV.adapter = feedAdapter
        binding.bookmarksRV.adapter = bookmarkAdapter
        binding.playlistsRV.adapter = playlistAdapter
        binding.playlistsRV.adapter?.registerAdapterDataObserver(object :
            RecyclerView.AdapterDataObserver() {
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                super.onItemRangeRemoved(positionStart, itemCount)
                if (itemCount == 0) {
                    binding.playlistsRV.isGone = true
                    binding.playlistsTV.isGone = true
                }
            }
        })
        binding.watchingRV.adapter = watchingAdapter

        binding.scroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val content = binding.scroll.getChildAt(0) ?: return@setOnScrollChangeListener
            val distanceToBottom = content.bottom - (binding.scroll.height + scrollY)
            if (distanceToBottom <= LOAD_MORE_THRESHOLD_PX) {
                loadMoreTrending()
            }
        }

        with(homeViewModel) {
            trending.observe(viewLifecycleOwner, ::showTrending)
            feed.observe(viewLifecycleOwner, ::showFeed)
            bookmarks.observe(viewLifecycleOwner, ::showBookmarks)
            playlists.observe(viewLifecycleOwner, ::showPlaylists)
            continueWatching.observe(viewLifecycleOwner, ::showContinueWatching)
            sharedShortsViewModel.shorts.observe(viewLifecycleOwner, ::showShorts)
            isLoading.observe(viewLifecycleOwner, ::updateLoading)
        }

        binding.featuredTV.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_subscriptionsFragment)
        }

        binding.watchingTV.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_watchHistoryFragment)
        }

        binding.trendingTV.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_trendsFragment)
        }

        binding.playlistsTV.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_libraryFragment)
        }

        binding.bookmarksTV.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_libraryFragment)
        }

        binding.refresh.setOnRefreshListener {
            binding.refresh.isRefreshing = true
            fetchHomeFeed(forceRefresh = true)
        }

        binding.trendingRegion.setOnClickListener {
            TrendsFragment.showChangeRegionDialog(requireContext()) {
                fetchHomeFeed(forceRefresh = true)
            }
        }

        val trendingCategories = MediaServiceRepository.instance.getTrendingCategories()
        binding.trendingCategory.isVisible = trendingCategories.size > 1
        binding.trendingCategory.setOnClickListener {
            val currentTrendingCategoryPref = PreferenceHelper.getString(
                PreferenceKeys.TRENDING_CATEGORY,
                DEFAULT_TRENDING_CATEGORY.name
            ).let { categoryName -> trendingCategories.first { it.name == categoryName } }

            val categories = trendingCategories.map { category ->
                category to getString(category.titleRes)
            }

            var selected = trendingCategories.indexOf(currentTrendingCategoryPref)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.category)
                .setSingleChoiceItems(
                    categories.map { it.second }.toTypedArray(),
                    selected
                ) { _, checked ->
                    selected = checked
                }
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ ->
                    PreferenceHelper.putString(
                        PreferenceKeys.TRENDING_CATEGORY,
                        trendingCategories[selected].name
                    )
                    fetchHomeFeed(forceRefresh = true)
                }
                .show()
        }

        binding.refreshButton.setOnClickListener {
            fetchHomeFeed(forceRefresh = true)
        }

        binding.changeInstance.setOnClickListener {
            redirectToIntentSettings()
        }
    }

    override fun onResume() {
        super.onResume()

        // Avoid re-fetching when re-entering the screen if it was loaded successfully, except when
        // the value of trending region has changed
        val isTrendingRegionChanged = homeViewModel.trending.value?.let {
            it.second.region != PreferenceHelper.getTrendingRegion(requireContext())
        } == true

        if (homeViewModel.loadedSuccessfully.value == false || isTrendingRegionChanged) {
            fetchHomeFeed()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        // The activity handles orientation changes without recreation, so
        // the XML-inflated span count would stay at the inflation-time
        // value (e.g. 1 in portrait) after rotating to landscape (e.g.
        // entering player fullscreen). Sync it with the new orientation.
        val trendingLayoutManager =
            _binding?.trendingRV?.layoutManager as? GridLayoutManager ?: return
        trendingLayoutManager.spanCount = resources.getInteger(R.integer.home_span_count)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun fetchHomeFeed(forceRefresh: Boolean = false) {
        // Shared with the Shorts tab and loaded in the background so it
        // never blocks the home sections.
        sharedShortsViewModel.loadShorts(force = true)
        binding.nothingHere.isGone = true
        val defaultItems = resources.getStringArray(R.array.homeTabItemsValues)
        val visibleItems = PreferenceHelper.getStringSet(HOME_TAB_CONTENT, defaultItems.toSet())

        homeViewModel.loadHomeFeed(
            context = requireContext(),
            subscriptionsViewModel = subscriptionsViewModel,
            visibleItems = visibleItems,
            onUnusualLoadTime = ::showChangeInstanceSnackBar,
            forceRefresh = forceRefresh
        )
    }

    private fun showTrending(trends: Pair<TrendingCategory, TrendsViewModel.TrendingStreams>?) {
        if (trends == null) return
        val (category, trendingStreams) = trends

        // cache the loaded trends in the [TrendsViewModel] so that the trends don't need to be
        // reloaded there
        val region = PreferenceHelper.getTrendingRegion(requireContext())
        trendsViewModel.setStreamsForCategory(
            category,
            TrendsViewModel.TrendingStreams(region, trendingStreams.streams, trendingStreams.nextPage)
        )

        trendingCategory = category
        allTrendingItems.clear()
        allTrendingItems.addAll(trendingStreams.streams)
        trendingNextPage = trendingStreams.nextPage
        trendingSearchNextPage = null
        trendingSearchStarted = false
        trendingShownCount = minOf(TRENDING_PAGE_SIZE, allTrendingItems.size)

        makeVisible(binding.trendingRV, binding.trendingTV)
        submitTrendingDisplayList()
    }

    /**
     * Opens the fullscreen Shorts pager (the Shorts tab) starting at the
     * short tapped on the home screen, instead of the regular watch page.
     */
    private fun openShortsAt(item: StreamItem) {
        sharedShortsViewModel.requestStartShort(item)
        // Selecting the bottom-nav item runs the same tab navigation as a
        // user tap on the Shorts tab.
        requireActivity().findViewById<BottomNavigationView>(R.id.bottomNav)
            .selectedItemId = R.id.shortsFragment
    }

    private fun showShorts(shortItems: List<StreamItem>?) {
        if (shortItems.isNullOrEmpty()) return

        shortsPool = filterBlockedChannels(
            shortItems,
            PreferenceHelper.getBlockedChannelKeys()
        )
        makeVisible(binding.shortsTV, binding.shortsRV)
        shortsAdapter.submitList(shortsPool.take(8))
        submitTrendingDisplayList()
    }

    private fun submitTrendingDisplayList() {
        val visibleItems = filterBlockedChannels(
            allTrendingItems,
            PreferenceHelper.getBlockedChannelKeys()
        )
        // Remember exactly what is being displayed, so the next refresh can
        // surface videos that have not been shown yet (charts do not paginate).
        homeViewModel.recordShownTrending(visibleItems.take(trendingShownCount))
        trendingAdapter.submitList(
            buildHomeTrendingItems(
                visibleItems,
                minOf(trendingShownCount, visibleItems.size),
                shortsPool
            )
        )
    }

    private fun loadMoreTrending() {
        if (isLoadingMoreTrending) return

        if (trendingShownCount < allTrendingItems.size) {
            trendingShownCount = minOf(trendingShownCount + TRENDING_PAGE_SIZE, allTrendingItems.size)
            submitTrendingDisplayList()
            return
        }

        val category = trendingCategory ?: return
        val region = PreferenceHelper.getTrendingRegion(requireContext())

        isLoadingMoreTrending = true
        viewLifecycleOwner.lifecycleScope.launch {
            // The trending kiosk often has no next page; when it is exhausted
            // (or fails), continue the home feed with paged search results
            // for the trending category instead of stopping at the bottom.
            val token = trendingNextPage
            val freshItems = if (token != null) {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        MediaServiceRepository.instance.getTrendingNextPage(region, category, token)
                    }.getOrNull()
                }
                trendingNextPage = result?.nextPage
                result?.streams.orEmpty()
            } else {
                val query = when {
                    category == TrendingCategory.ALL -> "trending"
                    category.isSearchBacked -> trendingSearchQuery(category, region)
                    else -> category.name.lowercase()
                }
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        if (!trendingSearchStarted) {
                            MediaServiceRepository.instance.getSearchResults(query, "videos")
                        } else {
                            val searchToken = trendingSearchNextPage
                                ?: return@runCatching null
                            MediaServiceRepository.instance.getSearchResultsNextPage(
                                query, "videos", searchToken
                            )
                        }
                    }.getOrNull()
                }
                trendingSearchStarted = true
                trendingSearchNextPage = result?.nextpage
                result?.items?.map { it.toStreamItem() }.orEmpty()
            }
            isLoadingMoreTrending = false

            val knownIds = allTrendingItems.map { it.url.orEmpty().toID() }.toMutableSet()
            val newItems = freshItems.filter {
                it.type == StreamItem.TYPE_STREAM &&
                    !it.url.isNullOrBlank() && knownIds.add(it.url.orEmpty().toID())
            }
            if (newItems.isEmpty()) {
                // Page yielded nothing new (all duplicates): keep the
                // already-advanced next token so the next scroll continues
                // the rotation/search instead of discarding the remaining
                // categories. A null token (exhausted) falls through to
                // the search continuation above on the next scroll.
                return@launch
            }

            allTrendingItems.addAll(newItems)
            trendingShownCount = minOf(trendingShownCount + TRENDING_PAGE_SIZE, allTrendingItems.size)
            submitTrendingDisplayList()
        }
    }

    private fun showFeed(streamItems: List<StreamItem>?) {
        if (streamItems == null) return

        makeVisible(binding.featuredRV, binding.featuredTV)
        val feedVideos = streamItems.take(20)

        feedAdapter.submitList(feedVideos)
    }

    private fun showBookmarks(bookmarks: List<PlaylistBookmark>?) {
        if (bookmarks == null) return

        makeVisible(binding.bookmarksTV, binding.bookmarksRV)
        bookmarkAdapter.submitList(bookmarks.map { bookmark ->
            CarouselPlaylist(
                id = bookmark.playlistId,
                title = bookmark.playlistName,
                thumbnail = bookmark.thumbnailUrl
            )
        })
    }

    private fun showPlaylists(playlists: List<Playlists>?) {
        if (playlists == null) return

        makeVisible(binding.playlistsRV, binding.playlistsTV)
        playlistAdapter.submitList(playlists.map { playlist ->
            CarouselPlaylist(
                id = playlist.id!!,
                thumbnail = playlist.thumbnail,
                title = playlist.name
            )
        })
    }

    private fun showContinueWatching(unwatchedVideos: List<StreamItem>?) {
        if (unwatchedVideos == null) return

        makeVisible(binding.watchingRV, binding.watchingTV)
        watchingAdapter.submitList(unwatchedVideos)
    }

    private fun updateLoading(isLoading: Boolean) {
        if (isLoading) {
            showLoading()
        } else {
            hideLoading()
        }
    }

    private fun showLoading() {
        binding.progress.isVisible = !binding.refresh.isRefreshing
        binding.nothingHere.isVisible = false
        binding.scroll.alpha = 0.3f
    }

    private fun hideLoading() {
        binding.progress.isVisible = false
        binding.refresh.isRefreshing = false

        val hasContent = homeViewModel.loadedSuccessfully.value == true
        if (hasContent) {
            showContent()
        } else {
            showNothingHere()
        }
        binding.scroll.alpha = 1.0f
    }

    private fun showNothingHere() {
        binding.nothingHere.isVisible = true
        binding.scroll.isVisible = false
    }

    private fun showContent() {
        binding.nothingHere.isVisible = false
        binding.scroll.isVisible = true
    }

    private fun showChangeInstanceSnackBar() {
        val root = _binding?.root ?: return
        Snackbar
            .make(root, R.string.suggest_change_instance, Snackbar.LENGTH_LONG)
            .apply {
                setAction(R.string.change) {
                    redirectToIntentSettings()
                }
                show()
            }
    }

    private fun redirectToIntentSettings() {
        val settingsIntent = Intent(context, SettingsActivity::class.java).apply {
            putExtra(SettingsActivity.REDIRECT_KEY, SettingsActivity.REDIRECT_TO_INTENT_SETTINGS)
        }
        startActivity(settingsIntent)
    }

    private fun makeVisible(vararg views: View) {
        views.forEach { it.isVisible = true }
    }

    companion object {
        private const val TRENDING_PAGE_SIZE = 10
        private const val LOAD_MORE_THRESHOLD_PX = 400
    }
}
