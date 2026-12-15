package io.github.theioihub.ytuber.enums.menuoption

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItem
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItemTitle

sealed class ChannelBottomSheetItem(
    @StringRes titleStringRes: Int,
    @DrawableRes drawableRes: Int?,
) : BottomSheetItem(
    title = BottomSheetItemTitle.StringResource(titleStringRes),
    drawable = drawableRes,
) {
    data object Share : ChannelBottomSheetItem(
        titleStringRes = R.string.share,
        drawableRes = R.drawable.ic_share,
    )

    data object PlayLatestVideos : ChannelBottomSheetItem(
        titleStringRes = R.string.play_latest_videos,
        drawableRes = R.drawable.ic_playlist,
    )

    data object PlayOnBackground : ChannelBottomSheetItem(
        titleStringRes = R.string.playOnBackground,
        drawableRes = R.drawable.ic_headphones,
    )

    data object AddToGroup : ChannelBottomSheetItem(
        titleStringRes = R.string.add_to_group,
        drawableRes = R.drawable.ic_add_to_bookmark,
    )

    data object DontRecommendChannel : ChannelBottomSheetItem(
        titleStringRes = R.string.dont_recommend_channel,
        drawableRes = R.drawable.ic_eye_crossed_out,
    )

    data object UnblockChannel : ChannelBottomSheetItem(
        titleStringRes = R.string.recommend_channel,
        drawableRes = R.drawable.ic_eye,
    )
}