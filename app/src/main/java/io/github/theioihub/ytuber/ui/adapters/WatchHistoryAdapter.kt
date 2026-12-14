package io.github.theioihub.ytuber.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ListAdapter
import io.github.theioihub.ytuber.api.obj.WatchHistoryEntry
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.VideoRowBinding
import io.github.theioihub.ytuber.db.DatabaseHolder
import io.github.theioihub.ytuber.db.obj.WatchHistoryItem
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.extensions.toLocalDate
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.parcelable.PlayerData
import io.github.theioihub.ytuber.ui.adapters.callbacks.DiffUtilItemCallback
import io.github.theioihub.ytuber.ui.base.BaseActivity
import io.github.theioihub.ytuber.ui.extensions.setFormattedDuration
import io.github.theioihub.ytuber.ui.extensions.setWatchProgressLength
import io.github.theioihub.ytuber.ui.sheets.VideoOptionsBottomSheet
import io.github.theioihub.ytuber.ui.viewholders.WatchHistoryViewHolder
import io.github.theioihub.ytuber.util.TextUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WatchHistoryAdapter(
    private val isVideoDownloaded: (String) -> Boolean,
    private val getWatchPosition: (String) -> Long?,
    private val onWatchStatusChanged: (WatchHistoryEntry, Boolean) -> Unit
) :
    ListAdapter<WatchHistoryEntry, WatchHistoryViewHolder>(DiffUtilItemCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WatchHistoryViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        val binding = VideoRowBinding.inflate(layoutInflater, parent, false)
        return WatchHistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: WatchHistoryViewHolder, position: Int) {
        val item =  getItem(position)!!
        val video = item.video

        holder.binding.apply {
            videoTitle.text = video.title
            channelName.text = video.uploaderName
            videoInfo.text =
                video.uploaded.toLocalDate().takeIf { !video.isLive }?.let { TextUtils.localizeDate(it) }
            ImageHelper.loadImage(video.thumbnail, thumbnail)

            if (video.duration != null) {
                // we pass in 0 for the uploadDate, as a future video cannot be watched already
                thumbnailDuration.setFormattedDuration(video.duration, null, 0)
                thumbnailDurationCard.isVisible = true
            } else {
                thumbnailDurationCard.isGone = true
            }

            if (video.uploaderAvatar != null) {
                ImageHelper.loadImage(video.uploaderAvatar, channelImage, true)
                channelImageContainer.isVisible = true
            } else {
                channelImageContainer.isGone = true
            }

            channelImage.setOnClickListener {
                NavigationHelper.navigateChannel(root.context, video.uploaderUrl)
            }

            root.setOnClickListener {
                NavigationHelper.navigateVideo(root.context, PlayerData(video.url?.toID()))
            }

            val activity = (root.context as BaseActivity)
            val fragmentManager = activity.supportFragmentManager
            root.setOnLongClickListener {
                fragmentManager.setFragmentResultListener(
                    VideoOptionsBottomSheet.VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    activity
                ) { _, result ->
                    val isVideoWatched = result.getBoolean(VideoOptionsBottomSheet.IS_VIDEO_WATCHED)
                    onWatchStatusChanged(item, isVideoWatched)
                    currentList.indexOf(item).takeIf { it >= 0 }?.let(::notifyItemChanged)
                }
                val sheet = VideoOptionsBottomSheet()
                sheet.arguments = bundleOf(IntentData.streamItem to video)
                sheet.show(fragmentManager, WatchHistoryAdapter::class.java.name)
                true
            }

            if (video.duration != null) watchProgress.setWatchProgressLength(
                getWatchPosition(video.url!!.toID()),
                video.duration
            ) else watchProgress.isGone = true
            downloadBadge.isVisible = isVideoDownloaded(video.url!!.toID())
        }
    }
}
