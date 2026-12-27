package io.github.theioihub.ytuber.ui.models

import android.content.Context
import android.os.Parcelable
import android.util.Log
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.api.TrendingCategory
import io.github.theioihub.ytuber.api.nextTrendingOffset
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.extensions.TAG
import io.github.theioihub.ytuber.extensions.toastFromMainDispatcher
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TrendsViewModel : ViewModel() {
    data class TrendingStreams(
        val region: String,
        val streams: List<StreamItem>,
        val nextPage: String? = null
    )

    val trendingVideos = MutableLiveData<Map<TrendingCategory, TrendingStreams>>()
    var recyclerViewState: Parcelable? = null

    private var currentJob: Job? = null
    private val trendingOffsets = mutableMapOf<TrendingCategory, Int>()
    private val trendingRegions = mutableMapOf<TrendingCategory, String>()

    fun fetchTrending(context: Context, category: TrendingCategory, forceRefresh: Boolean = false) {
        // cancel previously started, still running requests as users can only see one tab at a time,
        // so it doesn't make sense to continue loading the previously seen (now hidden) tab data
        runCatching { currentJob?.cancel() }

        currentJob = viewModelScope.launch {
            try {
                val region = PreferenceHelper.getTrendingRegion(context)
                val changed = trendingRegions[category] != null && trendingRegions[category] != region
                val offset = nextTrendingOffset(
                    current = trendingOffsets[category] ?: 0,
                    forceRefresh = forceRefresh,
                    changed = changed
                )
                trendingOffsets[category] = offset
                trendingRegions[category] = region
                val response = withContext(Dispatchers.IO) {
                    MediaServiceRepository.instance.getTrending(region, category, offset)
                }
                val streams = if (forceRefresh) response.streams.shuffled() else response.streams
                setStreamsForCategory(
                    category,
                    TrendingStreams(region, streams, response.nextPage)
                )
            } catch (e: Exception) {
                Log.e(TAG(), e.stackTraceToString())
                context.toastFromMainDispatcher(e.localizedMessage.orEmpty())
            }
        }
    }

    fun setStreamsForCategory(category: TrendingCategory, streams: TrendingStreams) {
        val newState = trendingVideos.value.orEmpty()
            .toMutableMap()
            .apply {
                put(category, streams)
            }
        trendingVideos.postValue(newState)
    }
}
