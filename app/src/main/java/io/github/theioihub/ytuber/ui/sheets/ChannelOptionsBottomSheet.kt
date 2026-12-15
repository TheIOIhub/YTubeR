package io.github.theioihub.ytuber.ui.sheets

import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.core.os.bundleOf
import com.google.android.material.snackbar.Snackbar
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.enums.ShareObjectType
import io.github.theioihub.ytuber.enums.menuoption.ChannelBottomSheetItem
import io.github.theioihub.ytuber.extensions.TAG
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.BackgroundHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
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
        val channelKey = channelId.toID()
        val isBlocked = channelKey.isNotBlank() &&
            channelKey in PreferenceHelper.getBlockedChannelKeys()
        val optionsList = mutableListOf(
            ChannelBottomSheetItem.Share,
            ChannelBottomSheetItem.PlayLatestVideos,
            ChannelBottomSheetItem.PlayOnBackground
        )
        if (subscribed) optionsList.add(ChannelBottomSheetItem.AddToGroup)
        optionsList.add(
            if (isBlocked) ChannelBottomSheetItem.UnblockChannel
            else ChannelBottomSheetItem.DontRecommendChannel
        )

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

                ChannelBottomSheetItem.DontRecommendChannel -> {
                    if (channelKey.isNotBlank()) {
                        PreferenceHelper.blockChannel(channelKey, channelName)
                        activity?.findViewById<View>(android.R.id.content)?.let { anchor ->
                            showChannelBlockedSnackbar(anchor, channelKey, channelName)
                        }
                    }
                }

                ChannelBottomSheetItem.UnblockChannel -> {
                    if (channelKey.isNotBlank()) {
                        PreferenceHelper.unblockChannel(channelKey)
                        activity?.findViewById<View>(android.R.id.content)?.let { anchor ->
                            val displayName = channelName?.takeIf { it.isNotBlank() } ?: channelKey
                            Snackbar
                                .make(
                                    anchor,
                                    getString(R.string.channel_unblocked, displayName),
                                    Snackbar.LENGTH_LONG
                                )
                                .setDuration(10_000)
                                .setAction(R.string.undo) {
                                    PreferenceHelper.blockChannel(channelKey, channelName)
                                }
                                .show()
                        }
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
