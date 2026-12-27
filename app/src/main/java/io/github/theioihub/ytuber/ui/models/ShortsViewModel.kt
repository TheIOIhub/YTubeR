package io.github.theioihub.ytuber.ui.models

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.theioihub.ytuber.api.ShortsFetcher
import io.github.theioihub.ytuber.api.ShortsPage
import io.github.theioihub.ytuber.api.mergeShortPages
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.extensions.toID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether a shorts load should start: forced refreshes always run, an
 * empty/missing list always (re)tries, a loaded non-empty list is reused.
 */
fun shouldLoadShorts(force: Boolean, hasValue: Boolean, isEmpty: Boolean): Boolean =
    force || !hasValue || isEmpty

/**
 * Index the fullscreen Shorts pager should start at: the tapped short
 * ([pendingStart]) when it is part of the feed, otherwise the first item.
 */
fun shortsStartIndex(items: List<StreamItem>, pendingStart: StreamItem?): Int {
    if (pendingStart == null) return 0
    val pendingId = pendingStart.url.orEmpty().toID()
    val index = items.indexOfFirst { it.url.orEmpty().toID() == pendingId }
    return if (index >= 0) index else 0
}

class ShortsViewModel : ViewModel() {
    val shorts = MutableLiveData<List<StreamItem>>(null)
    val isLoading = MutableLiveData(false)

    private var currentPage: ShortsPage? = null
    private var loadJob: Job? = null

    // Short tapped on the home screen that the fullscreen Shorts pager
    // should start at; consumed once by ShortsFragment.
    private var pendingStartShort: StreamItem? = null

    fun requestStartShort(item: StreamItem) {
        pendingStartShort = item
    }

    fun consumePendingStartShort(): StreamItem? =
        pendingStartShort.also { pendingStartShort = null }

    fun loadShorts(force: Boolean = false) {
        if (loadJob?.isActive == true && !force) return
        if (!shouldLoadShorts(force, shorts.value != null, shorts.value.isNullOrEmpty())) return

        loadJob?.cancel()
        isLoading.value = true
        loadJob = viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                runCatching { ShortsFetcher.fetchFirstPage() }.getOrNull()
            }
            currentPage = page
            val items = page?.items.orEmpty()
            shorts.value = if (force && items.isNotEmpty()) items.shuffled() else items
            isLoading.value = false
        }
    }

    fun loadMore() {
        val page = currentPage ?: return
        if ((page.nextPage == null && page.channelNextPages.isEmpty() &&
                page.reelContinuation == null) || loadJob?.isActive == true) return

        isLoading.value = true
        loadJob = viewModelScope.launch {
            val nextPage = withContext(Dispatchers.IO) {
                runCatching { ShortsFetcher.fetchNextPage(page) }.getOrNull()
            }
            if (nextPage != null) {
                currentPage = nextPage
                shorts.value = mergeShortPages(shorts.value.orEmpty(), nextPage.items)
            }
            isLoading.value = false
        }
    }
}
