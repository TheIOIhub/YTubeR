package io.github.theioihub.ytuber.ui.sheets

import android.os.Bundle
import android.util.Log
import androidx.core.os.bundleOf
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.enums.ShareObjectType
import io.github.theioihub.ytuber.enums.menuoption.ChannelBottomSheetItem
import io.github.theioihub.ytuber.extensions.TAG
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.BackgroundHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.helpers.ShareHelper
import io.github.theioihub.ytuber.obj.ChannelIdentifier
import io.github.theioihub.ytuber.obj.ShareData
import io.github.theioihub.ytuber.parcelable.PlayerData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dialog with different options for a selected video.
 *
 * Needs the [channelId] to load the content from the right video.
 */
class ChannelOptionsBottomSheet : BaseBottomSheet() {
    private lateinit var channelId: String
    private var channelName: String? = null
    private var subscribed: Boolean = false
    private var channelAvatar: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        channelId = arguments?.getString(IntentData.channelId)!!
        channelName = arguments?.getString(IntentData.channelName)
        channelAvatar = arguments?.getString(IntentData.channelAvatar)
        subscribed = arguments?.getBoolean(IntentData.isSubscribed, false) ?: false

        setTitle(channelName)

        // List that stores the different menu options. In the future could be add more options here.
        val optionsList = mutableListOf(
            ChannelBottomSheetItem.Share,
            ChannelBottomSheetItem.PlayLatestVideos,
            ChannelBottomSheetItem.PlayOnBackground
        )
        if (subscribed) optionsList.add(ChannelBottomSheetItem.AddToGroup)

        setItems(optionsList) { which ->
            when (optionsList[which]) {
                ChannelBottomSheetItem.Share -> {
                    ShareHelper.shareLink(
                        parentFragmentManager, requireContext(), channelId,
                        ShareObjectType.CHANNEL,
                        ShareData(
                            title = channelName,
                            previewImageUrl = channelAvatar
                        )
                    )
                }

                ChannelBottomSheetItem.AddToGroup -> {
                    val sheet = AddChannelToGroupSheet().apply {
                        arguments = bundleOf(IntentData.channelId to channelId)
                    }
                    sheet.show(parentFragmentManager, null)
                }

                ChannelBottomSheetItem.PlayLatestVideos -> {
                    try {
                        val channel = withContext(Dispatchers.IO) {
                            MediaServiceRepository.instance.getChannel(
                                ChannelIdentifier.Id(channelId)
                            )
                        }
                        channel.relatedStreams.firstOrNull()?.url?.toID()?.let {
                            NavigationHelper.navigateVideo(
                                requireContext(),
                                PlayerData(
                                    it,
                                    channelId = channelId
                                )
                            )
                        }
                    } catch (e: Exception) {
                        Log.e(TAG(), e.toString())
                    }
                }

                ChannelBottomSheetItem.PlayOnBackground -> {
                    try {
                        val channel = withContext(Dispatchers.IO) {
                            MediaServiceRepository.instance.getChannel(
                                ChannelIdentifier.Id(channelId)
                            )
                        }
                        channel.relatedStreams.firstOrNull()?.url?.toID()?.let {
                            BackgroundHelper.playOnBackground(
                                requireContext(),
                                PlayerData(
                                    videoId = it,
                                    channelId = channelId
                                )
                            )
                        }
                    } catch (e: Exception) {
                        Log.e(TAG(), e.toString())
                    }
                }
            }
        }
    }
}
