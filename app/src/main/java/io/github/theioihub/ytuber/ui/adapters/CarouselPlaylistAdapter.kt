package io.github.theioihub.ytuber.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.recyclerview.widget.ListAdapter
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.CarouselPlaylistThumbnailBinding
import io.github.theioihub.ytuber.enums.PlaylistType
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.ui.adapters.callbacks.DiffUtilItemCallback
import io.github.theioihub.ytuber.ui.base.BaseActivity
import io.github.theioihub.ytuber.ui.sheets.PlaylistOptionsBottomSheet
import io.github.theioihub.ytuber.ui.viewholders.CarouselPlaylistViewHolder

data class CarouselPlaylist(
    val id: String,
    val title: String?,
    val thumbnail: String?
)

class CarouselPlaylistAdapter(private val playlistType: PlaylistType) : ListAdapter<CarouselPlaylist, CarouselPlaylistViewHolder>(
    DiffUtilItemCallback()
) {
    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): CarouselPlaylistViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        return CarouselPlaylistViewHolder(CarouselPlaylistThumbnailBinding.inflate(layoutInflater))
    }

    override fun onBindViewHolder(
        holder: CarouselPlaylistViewHolder,
        position: Int
    ) {
        val item = getItem(position)!!

        with(holder.binding) {
            playlistName.text = item.title
            ImageHelper.loadImage(item.thumbnail, thumbnail)

            root.setOnClickListener {
                NavigationHelper.navigatePlaylist(root.context, item.id, playlistType)
            }

            root.setOnLongClickListener {
                val playlistOptionsDialog = PlaylistOptionsBottomSheet()
                playlistOptionsDialog.arguments = bundleOf(
                    IntentData.playlistId to item.id,
                    IntentData.playlistName to item.title,
                    IntentData.playlistType to playlistType,
                    IntentData.playlistThumbnail to item.thumbnail,
                )
                playlistOptionsDialog.show((root.context as BaseActivity).supportFragmentManager)

                true
            }
        }
    }
}