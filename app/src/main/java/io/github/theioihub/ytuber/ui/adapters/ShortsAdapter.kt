package io.github.theioihub.ytuber.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.ShortItemBinding
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.parcelable.PlayerData
import io.github.theioihub.ytuber.ui.adapters.callbacks.DiffUtilItemCallback
import io.github.theioihub.ytuber.ui.base.BaseActivity
import io.github.theioihub.ytuber.ui.extensions.setFormattedDuration
import io.github.theioihub.ytuber.ui.sheets.VideoOptionsBottomSheet
import io.github.theioihub.ytuber.util.TextUtils

class ShortsAdapter(
    private val itemWidthDp: Int? = null,
    private val onShortClick: ((StreamItem) -> Unit)? = null
) : ListAdapter<StreamItem, ShortsAdapter.ShortViewHolder>(DiffUtilItemCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ShortViewHolder {
        val binding = ShortItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        if (itemWidthDp != null) {
            val widthPx = (itemWidthDp * parent.context.resources.displayMetrics.density).toInt()
            binding.root.layoutParams = RecyclerView.LayoutParams(widthPx, RecyclerView.LayoutParams.WRAP_CONTENT)
        }
        return ShortViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ShortViewHolder, position: Int) {
        val video = getItem(holder.bindingAdapterPosition)
        val videoId = video.url.orEmpty().toID()

        with(holder.binding) {
            shortTitle.text = video.title
            shortInfo.text = TextUtils.formatViewsString(root.context, video.views ?: -1, video.uploaded)
            video.duration?.let { thumbnailDuration.setFormattedDuration(it, true, video.uploaded) }
            ImageHelper.loadImage(video.thumbnail, thumbnail)

            root.setOnClickListener {
                // Home screens override this to open the fullscreen Shorts
                // pager at the tapped short instead of the watch page.
                if (onShortClick != null) {
                    onShortClick.invoke(video)
                } else {
                    NavigationHelper.navigateVideo(root.context, PlayerData(videoId))
                }
            }
            root.setOnLongClickListener {
                val activity = root.context as? BaseActivity ?: return@setOnLongClickListener false
                val sheet = VideoOptionsBottomSheet().apply {
                    arguments = bundleOf(IntentData.streamItem to video)
                }
                sheet.show(activity.supportFragmentManager, VideoOptionsBottomSheet::class.java.name)
                true
            }
        }
    }

    class ShortViewHolder(val binding: ShortItemBinding) : RecyclerView.ViewHolder(binding.root)
}
