package io.github.theioihub.ytuber.ui.adapters

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.api.LiveChatMessage
import io.github.theioihub.ytuber.databinding.LiveChatItemBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LiveChatAdapter :
    ListAdapter<LiveChatMessage, LiveChatAdapter.LiveChatViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LiveChatViewHolder {
        val binding = LiveChatItemBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LiveChatViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LiveChatViewHolder, position: Int) {
        val message = getItem(holder.bindingAdapterPosition)
        with(holder.binding) {
            author.text = message.author
            author.setTextColor(
                if (message.isPaid) PAID_COLOR else AUTHOR_COLORS[message.author.hashCode().mod(AUTHOR_COLORS.size)]
            )
            messageText.text = message.text
            timestamp.text = if (message.timestampUsec > 0) {
                TIME_FORMAT.format(Date(message.timestampUsec / 1000))
            } else {
                ""
            }
        }
    }

    class LiveChatViewHolder(val binding: LiveChatItemBinding) :
        RecyclerView.ViewHolder(binding.root)

    companion object {
        private val TIME_FORMAT = SimpleDateFormat("HH:mm", Locale.getDefault())
        private const val PAID_COLOR = 0xFFFFC107.toInt()
        private val AUTHOR_COLORS = intArrayOf(
            Color.parseColor("#3EA6FF"),
            Color.parseColor("#FF6B6B"),
            Color.parseColor("#4ECDC4"),
            Color.parseColor("#FFA62B"),
            Color.parseColor("#B388FF"),
            Color.parseColor("#7BC47F"),
            Color.parseColor("#F48FB1")
        )
    }
}

private object DiffCallback : DiffUtil.ItemCallback<LiveChatMessage>() {
    override fun areItemsTheSame(oldItem: LiveChatMessage, newItem: LiveChatMessage): Boolean =
        oldItem.id == newItem.id

    override fun areContentsTheSame(oldItem: LiveChatMessage, newItem: LiveChatMessage): Boolean =
        oldItem == newItem
}
