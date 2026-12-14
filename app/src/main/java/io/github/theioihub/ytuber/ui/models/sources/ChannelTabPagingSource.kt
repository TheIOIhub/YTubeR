package io.github.theioihub.ytuber.ui.models.sources

import androidx.paging.PagingSource
import androidx.paging.PagingState
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.api.obj.ChannelTab
import io.github.theioihub.ytuber.api.obj.ContentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ChannelTabPagingSource(
    private val tab: ChannelTab,
    private val onSortingChips: (Map<String, String>) -> Unit,
): PagingSource<String, ContentItem>() {
    override fun getRefreshKey(state: PagingState<String, ContentItem>) = null

    override suspend fun load(params: LoadParams<String>): LoadResult<String, ContentItem> {
        return try {
            val resp = withContext(Dispatchers.IO) {
                MediaServiceRepository.instance.getChannelTab(tab.data, params.key)
            }

            resp.sortingOptions?.let {
                withContext(Dispatchers.Main) {
                    onSortingChips(it)
                }
            }

            LoadResult.Page(resp.content, null, resp.nextpage)
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }
}