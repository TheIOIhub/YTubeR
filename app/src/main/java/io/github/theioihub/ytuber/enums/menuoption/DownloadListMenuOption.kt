package io.github.theioihub.ytuber.enums.menuoption

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItem
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItemTitle

sealed class DownloadListMenuOption(
    @StringRes titleStringRes: Int,
    @DrawableRes drawableRes: Int,
) : BottomSheetItem(
    title = BottomSheetItemTitle.StringResource(titleStringRes),
    drawable = drawableRes,
) {
    data object PlayOnBackground :
        DownloadListMenuOption(R.string.playOnBackground, R.drawable.ic_headphones)

    data object PlayNext : DownloadListMenuOption(R.string.play_next, R.drawable.ic_playlist)
    data object AddToQueue : DownloadListMenuOption(R.string.add_to_queue, R.drawable.ic_queue)
    data object Share : DownloadListMenuOption(R.string.share, R.drawable.ic_share)
    data object Delete : DownloadListMenuOption(R.string.delete, R.drawable.ic_delete)
    data object Export : DownloadListMenuOption(R.string.export, R.drawable.ic_export)
    data object GoToVideo : DownloadListMenuOption(R.string.go_to_video, R.drawable.ic_play)
}