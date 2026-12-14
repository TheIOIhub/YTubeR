package io.github.theioihub.ytuber.ui.adapters

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.databinding.ShortPagerItemBinding
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.ui.adapters.callbacks.DiffUtilItemCallback

class ShortsPagerAdapter(private val callbacks: Callbacks) :
    ListAdapter<StreamItem, ShortsPagerAdapter.ShortPagerViewHolder>(DiffUtilItemCallback()) {

    interface Callbacks {
        fun onLikeClick(item: StreamItem)
        fun onDislikeClick(item: StreamItem)
        fun onCommentClick(item: StreamItem)
        fun onShareClick(item: StreamItem)
        fun onSubscribeClick(item: StreamItem)
        fun onChannelClick(item: StreamItem)
        fun onAudioClick(item: StreamItem)
        fun onMoreClick(item: StreamItem)
    }

    val likedIds = mutableSetOf<String>()
    val dislikedIds = mutableSetOf<String>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ShortPagerViewHolder {
        val binding = ShortPagerItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ShortPagerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ShortPagerViewHolder, position: Int) {
        val item = getItem(holder.bindingAdapterPosition)
        val videoId = item.url.orEmpty().toID()

        with(holder.binding) {
            shortTitle.text = item.title
            channelName.text = item.uploaderName
            ImageHelper.loadImage(item.thumbnail, thumbnailBackground)
            ImageHelper.loadImage(item.uploaderAvatar, channelAvatar, true)

            likeIcon.setColorFilter(if (videoId in likedIds) Color.RED else Color.WHITE)
            dislikeIcon.setColorFilter(if (videoId in dislikedIds) Color.RED else Color.WHITE)

            likeBtn.setOnClickListener {
                toggleLike(videoId, holder.bindingAdapterPosition)
                callbacks.onLikeClick(item)
            }
            dislikeBtn.setOnClickListener {
                toggleDislike(videoId, holder.bindingAdapterPosition)
                callbacks.onDislikeClick(item)
            }
            commentBtn.setOnClickListener { callbacks.onCommentClick(item) }
            shareBtn.setOnClickListener { callbacks.onShareClick(item) }
            audioBtn.setOnClickListener { callbacks.onAudioClick(item) }
            moreBtn.setOnClickListener { callbacks.onMoreClick(item) }
            subscribeBtn.setOnClickListener { callbacks.onSubscribeClick(item) }
            channelAvatarContainer.setOnClickListener { callbacks.onChannelClick(item) }
            channelName.setOnClickListener { callbacks.onChannelClick(item) }
        }
    }

    private fun toggleLike(videoId: String, position: Int) {
        if (!likedIds.add(videoId)) {
            likedIds.remove(videoId)
        } else {
            dislikedIds.remove(videoId)
        }
        notifyItemChanged(position)
    }

    private fun toggleDislike(videoId: String, position: Int) {
        if (!dislikedIds.add(videoId)) {
            dislikedIds.remove(videoId)
        } else {
            likedIds.remove(videoId)
        }
        notifyItemChanged(position)
    }

    class ShortPagerViewHolder(val binding: ShortPagerItemBinding) :
        RecyclerView.ViewHolder(binding.root)
}
