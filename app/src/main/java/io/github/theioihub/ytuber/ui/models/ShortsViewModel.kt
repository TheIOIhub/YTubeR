package io.github.theioihub.ytuber.ui.models

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.theioihub.ytuber.api.ShortsFetcher
import io.github.theioihub.ytuber.api.ShortsPage
import io.github.theioihub.ytuber.api.mergeShortPages
import io.github.theioihub.ytuber.api.obj.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ShortsViewModel : ViewModel() {
    val shorts = MutableLiveData<List<StreamItem>>(null)
    val isLoading = MutableLiveData(false)

    private var currentPage: ShortsPage? = null
    private var loadJob: Job? = null

    fun loadShorts() {
        if (shorts.value != null || loadJob?.isActive == true) return

        isLoading.value = true
        loadJob = viewModelScope.launch {
            val page = withContext(Dispatchers.IO) {
                runCatching { ShortsFetcher.fetchFirstPage() }.getOrNull()
            }
            currentPage = page
            shorts.value = page?.items.orEmpty()
            isLoading.value = false
        }
    }

    fun loadMore() {
        val page = currentPage ?: return
        if (page.nextPage == null || loadJob?.isActive == true) return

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
