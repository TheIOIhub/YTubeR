package io.github.theioihub.ytuber.ui.sheets

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.fragment.app.setFragmentResult
import androidx.media3.common.util.UnstableApi
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.enums.ShareObjectType
import io.github.theioihub.ytuber.enums.menuoption.DownloadListMenuOption
import io.github.theioihub.ytuber.extensions.parcelable
import io.github.theioihub.ytuber.extensions.serializable
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.BackgroundHelper
import io.github.theioihub.ytuber.helpers.ContextHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.helpers.ShareHelper
import io.github.theioihub.ytuber.obj.ShareData
import io.github.theioihub.ytuber.parcelable.PlayerData
import io.github.theioihub.ytuber.ui.activities.NoInternetActivity
import io.github.theioihub.ytuber.ui.dialogs.DownloadExportDialog
import io.github.theioihub.ytuber.ui.fragments.DownloadTab
import io.github.theioihub.ytuber.util.PlayingQueue
import io.github.theioihub.ytuber.util.PlayingQueueMode

@UnstableApi
class DownloadOptionsBottomSheet : BaseBottomSheet() {
    private lateinit var videoId: String

    private val exportFilePicker =
        registerForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { outputUri ->
            if (outputUri == null) return@registerForActivityResult

            DownloadExportDialog().apply {
                arguments = Bundle().apply {
                    putString(IntentData.videoId, videoId)
                    putString(IntentData.outputUri, outputUri.toString())
                }
            }.show(requireActivity().supportFragmentManager, null)

            dismiss()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val streamItem = arguments?.parcelable<StreamItem>(IntentData.streamItem)!!
        videoId = streamItem.url!!.toID()
        val downloadTab = arguments?.serializable<DownloadTab>(IntentData.downloadTab)!!
        val playlistId = arguments?.getString(IntentData.playlistId)

        val options = mutableListOf(
            DownloadListMenuOption.PlayOnBackground,
            DownloadListMenuOption.Share,
            DownloadListMenuOption.Delete,
            DownloadListMenuOption.Export,
        )

        // can't navigate to video while in offline activity
        if (ContextHelper.tryUnwrapActivity<NoInternetActivity>(requireContext()) == null) {
            options += DownloadListMenuOption.GoToVideo
        }

        val isSelectedVideoCurrentlyPlaying = PlayingQueue.getCurrent()?.url?.toID() == videoId
        if (!isSelectedVideoCurrentlyPlaying && PlayingQueue.isNotEmpty() && PlayingQueue.queueMode == PlayingQueueMode.OFFLINE) {
            options += DownloadListMenuOption.PlayNext
            options += DownloadListMenuOption.AddToQueue
        }

        setItems(options) { which ->
            val playerData = PlayerData(
                videoId,
                playlistId = playlistId,
                downloadTab = downloadTab,
                isOffline = true
            )

            when (options[which]) {
                DownloadListMenuOption.PlayOnBackground -> {
                    BackgroundHelper.playOnBackground(requireContext(), playerData)
                }

                DownloadListMenuOption.GoToVideo -> {
                    NavigationHelper.navigateVideo(requireContext(), playerData)
                }

                DownloadListMenuOption.Share -> {
                    ShareHelper.shareLink(
                        parentFragmentManager,
                        requireContext(),
                        videoId,
                        ShareObjectType.VIDEO,
                        ShareData(
                            title = streamItem.title,
                            previewImageUrl = streamItem.thumbnail
                        )
                    )
                }

                DownloadListMenuOption.Delete -> {
                    setFragmentResult(DELETE_DOWNLOAD_REQUEST_KEY, bundleOf())
                }

                DownloadListMenuOption.PlayNext -> {
                    PlayingQueue.addAsNext(streamItem)
                }

                DownloadListMenuOption.AddToQueue -> {
                    PlayingQueue.add(streamItem)
                }

                DownloadListMenuOption.Export -> {
                    exportFilePicker.launch(streamItem.title)
                    // dismissing now would cause the exportFilePicker to be dropped before
                    // the file is actually chosen by the user
                    autoDismiss = false
                }
            }
        }

        super.onCreate(savedInstanceState)
    }

    companion object {
        const val DELETE_DOWNLOAD_REQUEST_KEY = "delete_download_request_key"
    }
}
