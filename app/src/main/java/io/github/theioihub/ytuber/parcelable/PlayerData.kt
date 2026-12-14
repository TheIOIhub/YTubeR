package io.github.theioihub.ytuber.parcelable

import android.os.Parcelable
import io.github.theioihub.ytuber.ui.fragments.DownloadSortingOrder
import io.github.theioihub.ytuber.ui.fragments.DownloadTab
import kotlinx.parcelize.Parcelize

@Parcelize
data class PlayerData(
    val videoId: String?,
    val playlistId: String? = null,
    val channelId: String? = null,
    val keepQueue: Boolean = false,
    val timestamp: Long = 0,
    val shuffle: Boolean = false,
    val isOffline: Boolean = false,
    val downloadTab: DownloadTab? = null,
    val downloadSortingOrder: DownloadSortingOrder? = null,
) : Parcelable
