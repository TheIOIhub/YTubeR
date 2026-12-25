package io.github.theioihub.ytuber.ui.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.api.SponsorBlockLabelHelper
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.ShortShelfRowBinding
import io.github.theioihub.ytuber.databinding.TrendingRowBinding
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.helpers.PlayerHelper
import io.github.theioihub.ytuber.parcelable.PlayerData
import io.github.theioihub.ytuber.ui.base.BaseActivity
import io.github.theioihub.ytuber.ui.extensions.setFormattedDuration
import io.github.theioihub.ytuber.ui.extensions.setWatchProgressLength
import io.github.theioihub.ytuber.ui.sheets.VideoOptionsBottomSheet
import io.github.theioihub.ytuber.util.DeArrowUtil
import io.github.theioihub.ytuber.util.TextUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface HomeTrendingItem {
    data class Video(val item: StreamItem) : HomeTrendingItem
    data class Shelf(val index: Int, val items: List<StreamItem>) : HomeTrendingItem
}

/**
 * Builds the home trending display list: the shown videos with a full-width
 * Shorts shelf inserted after every 5th video. Shelf blocks take successive
 * slices of [shortsPool] starting after the top shelf's first 8 items, so
 * each block shows different thumbnails; slices wrap without repeats
 * inside a block. An empty pool yields videos only.
 */
fun buildHomeTrendingItems(
    videos: List<StreamItem>,
    shownCount: Int,
    shortsPool: List<StreamItem>
): List<HomeTrendingItem> {
    val result = mutableListOf<HomeTrendingItem>()
    var shelfIndex = 0
    videos.take(shownCount.coerceIn(0, videos.size)).forEachIndexed { index, video ->
        result += HomeTrendingItem.Video(video)
        if ((index + 1) % 5 == 0 && shortsPool.isNotEmpty()) {
            val offset = 8 + shelfIndex * 8
            val slice = (0 until 8)
                .map { shortsPool[(offset + it) % shortsPool.size] }
                .distinctBy { it.url.orEmpty().toID() }
            if (slice.isNotEmpty()) {
                result += HomeTrendingItem.Shelf(shelfIndex, slice)
            }
            shelfIndex++
        }
    }
    return result
}

/**
 * Span size of a trending item within the grid: videos take one column,
 * Shorts shelves always span the whole grid. Returning the grid's own
 * span count (instead of a resource value that can change mid-rotation
 * while the layout manager still holds the old count) guarantees the
 * span never exceeds what the [androidx.recyclerview.widget.GridLayoutManager]
 * allows.
 */
fun homeTrendingSpanSize(item: HomeTrendingItem?, gridSpanCount: Int): Int =
    if (item is HomeTrendingItem.Shelf) gridSpanCount.coerceAtLeast(1) else 1

/**
 * Trending grid adapter for the home screen: video rows (same binding as
 * [VideoCardsAdapter]'s trending rows) plus full-width Shorts shelves.
 */
class HomeTrendingAdapter(
    private val onShortClick: ((StreamItem) -> Unit)? = null
) : ListAdapter<HomeTrendingItem, RecyclerView.ViewHolder>(HomeTrendingDiffCallback) {

    override fun getItemViewType(position: Int): Int =
        if (currentList[position] is HomeTrendingItem.Shelf) SHELF_TYPE else VIDEO_TYPE

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == SHELF_TYPE) {
            ShelfViewHolder(ShortShelfRowBinding.inflate(inflater, parent, false), onShortClick)
        } else {
            VideoViewHolder(TrendingRowBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val entry = getItem(holder.bindingAdapterPosition)) {
            is HomeTrendingItem.Video -> bindVideo(holder as VideoViewHolder, entry.item, position)
            is HomeTrendingItem.Shelf -> bindShelf(holder as ShelfViewHolder, entry)
        }
    }

    @SuppressLint("SetTextI18n")
    private fun bindVideo(holder: VideoViewHolder, video: StreamItem, position: Int) {
        val videoId = video.url.orEmpty().toID()
        val context = holder.binding.root.context
        val activity = context as BaseActivity
        val fragmentManager = activity.supportFragmentManager

        with(holder.binding) {
            watchProgress.setWatchProgressLength(videoId, video.duration ?: 0L)

            textViewTitle.text = video.title
            textViewChannel.text = TextUtils.formatViewsString(
                root.context,
                video.views ?: -1,
                video.uploaded,
                video.uploaderName
            )

            video.duration?.let {
                thumbnailDuration.setFormattedDuration(
                    it,
                    video.isShort,
                    video.uploaded
                )
            }
            ImageHelper.loadImage(video.thumbnail, thumbnail)

            if (video.uploaderAvatar != null) {
                channelImageContainer.isVisible = true
                ImageHelper.loadImage(video.uploaderAvatar, channelImage, true)
                channelImage.setOnClickListener {
                    NavigationHelper.navigateChannel(root.context, video.uploaderUrl)
                }
            } else {
                channelImageContainer.isGone = true
                textViewChannel.setOnClickListener {
                    NavigationHelper.navigateChannel(root.context, video.uploaderUrl)
                }
            }
            root.setOnClickListener {
                NavigationHelper.navigateVideo(root.context, PlayerData(videoId))
            }

            root.setOnLongClickListener {
                fragmentManager.setFragmentResultListener(
                    VideoOptionsBottomSheet.VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    activity
                ) { _, _ ->
                    notifyItemChanged(position)
                }
                val sheet = VideoOptionsBottomSheet()
                sheet.arguments = bundleOf(IntentData.streamItem to video)
                sheet.show(fragmentManager, VideoCardsAdapter::class.java.name)
                true
            }

            sponsorBadgeCard.isVisible = false
            CoroutineScope(Dispatchers.IO).launch {
                if (PlayerHelper.sponsorBlockEnabled) {
                    val sponsor = SponsorBlockLabelHelper.getVideoLabels(videoId)
                    withContext(Dispatchers.Main) {
                        val category = sponsor?.segments?.firstOrNull()?.category
                        sponsorBadgeCard.isVisible = category != null
                        SponsorBlockLabelHelper.categoryIcon(category)?.let {
                            sponsorBadgeIcon.setImageDrawable(
                                context.getDrawable(it)
                            )
                        }
                        sponsorBadgeIcon.tooltipText =
                            SponsorBlockLabelHelper.categoryLabel(category)
                                ?.let { context.getString(it) }
                    }
                }

                DeArrowUtil.deArrowVideoId(videoId)?.let { (title, thumbnail) ->
                    withContext(Dispatchers.Main) {
                        if (title != null) this@with.textViewTitle.text = title
                        if (thumbnail != null) ImageHelper.loadImage(thumbnail, this@with.thumbnail)
                    }
                }
            }
        }
    }

    private fun bindShelf(holder: ShelfViewHolder, shelf: HomeTrendingItem.Shelf) {
        (holder.binding.shelfRV.adapter as ShortsAdapter).submitList(shelf.items)
    }

    class VideoViewHolder(val binding: TrendingRowBinding) : RecyclerView.ViewHolder(binding.root)

    class ShelfViewHolder(
        val binding: ShortShelfRowBinding,
        onShortClick: ((StreamItem) -> Unit)?
    ) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.shelfRV.layoutManager =
                LinearLayoutManager(binding.shelfRV.context, RecyclerView.HORIZONTAL, false)
            binding.shelfRV.adapter = ShortsAdapter(itemWidthDp = 140, onShortClick = onShortClick)
        }
    }

    companion object {
        private const val VIDEO_TYPE = 0
        private const val SHELF_TYPE = 1
    }
}

private object HomeTrendingDiffCallback : DiffUtil.ItemCallback<HomeTrendingItem>() {
    override fun areItemsTheSame(oldItem: HomeTrendingItem, newItem: HomeTrendingItem): Boolean =
        when {
            oldItem is HomeTrendingItem.Video && newItem is HomeTrendingItem.Video ->
                oldItem.item.url.orEmpty().toID() == newItem.item.url.orEmpty().toID()
            oldItem is HomeTrendingItem.Shelf && newItem is HomeTrendingItem.Shelf ->
                oldItem.index == newItem.index
            else -> false
        }

    override fun areContentsTheSame(oldItem: HomeTrendingItem, newItem: HomeTrendingItem): Boolean =
        oldItem == newItem
}
