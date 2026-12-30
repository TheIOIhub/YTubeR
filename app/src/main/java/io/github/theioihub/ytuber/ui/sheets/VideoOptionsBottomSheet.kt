package io.github.theioihub.ytuber.ui.sheets

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.NavHostFragment
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.channelKey
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.WatchHistoryEntryMetadata
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.enums.ShareObjectType
import io.github.theioihub.ytuber.enums.menuoption.VideoBottomSheetItem
import io.github.theioihub.ytuber.extensions.parcelable
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.extensions.toastFromMainDispatcher
import io.github.theioihub.ytuber.helpers.DownloadHelper
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.helpers.PlayerHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.helpers.ShareHelper
import io.github.theioihub.ytuber.obj.ShareData
import io.github.theioihub.ytuber.parcelable.PlayerData
import io.github.theioihub.ytuber.repo.UserDataRepositoryHelper
import io.github.theioihub.ytuber.ui.activities.MainActivity
import io.github.theioihub.ytuber.ui.dialogs.AddToPlaylistDialog
import io.github.theioihub.ytuber.ui.fragments.SubscriptionsFragment
import io.github.theioihub.ytuber.util.PlayingQueue
import io.github.theioihub.ytuber.util.PlayingQueueMode
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dialog with different options for a selected video.
 *
 * Needs the [streamItem] to load the content from the right video.
 */
class VideoOptionsBottomSheet : BaseBottomSheet() {
    private lateinit var streamItem: StreamItem

    private suspend fun onOptionSelect(
        option: VideoBottomSheetItem,
        videoId: String,
        playlistId: String?
    ) {
        when (option) {
            // Start the background mode
            VideoBottomSheetItem.PlayOnBackground -> {
                NavigationHelper.navigateVideo(
                    requireContext(),
                    playerData = PlayerData(
                        videoId = videoId,
                        playlistId = playlistId,
                    ),
                    audioOnlyPlayerRequested = true
                )
            }
            // Add Video to Playlist Dialog
            VideoBottomSheetItem.AddToPlaylist -> {
                AddToPlaylistDialog().apply {
                    arguments = bundleOf(IntentData.videoInfo to streamItem)
                }.show(
                    parentFragmentManager,
                    AddToPlaylistDialog::class.java.name
                )
            }

            VideoBottomSheetItem.Download -> {
                DownloadHelper.startDownloadDialog(
                    requireContext(),
                    parentFragmentManager,
                    videoId
                )
            }

            VideoBottomSheetItem.Share -> {
                ShareHelper.shareLink(
                    // using parentFragmentManager is important here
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

            VideoBottomSheetItem.PlayNext -> {
                PlayingQueue.addAsNext(streamItem)
            }

            VideoBottomSheetItem.AddToQueue -> {
                PlayingQueue.add(streamItem)
            }

            VideoBottomSheetItem.MarkAsWatched -> {
                withContext(Dispatchers.IO) {
                    if (PlayerHelper.watchHistoryEnabled) {
                        runCatching {
                            UserDataRepositoryHelper.userDataRepository.addToWatchHistory(
                                streamItem.toWatchHistoryEntry(
                                    Long.MAX_VALUE
                                )
                            )
                        }
                    }

                    val watchPosition = WatchHistoryEntryMetadata(
                        videoId = videoId,
                        addedDate = -1,
                        finished = true,
                        positionMillis = Long.MAX_VALUE
                    )
                    UserDataRepositoryHelper.userDataRepository
                        .updateWatchHistoryEntry(watchPosition)
                }
                if (PreferenceHelper.getBoolean(PreferenceKeys.HIDE_WATCHED_FROM_FEED, false)) {
                    // get the host fragment containing the current fragment
                    val navHostFragment = (context as MainActivity).supportFragmentManager
                        .findFragmentById(R.id.fragment) as NavHostFragment?
                    // get the current fragment
                    val fragment = navHostFragment?.childFragmentManager?.fragments
                        ?.firstOrNull() as? SubscriptionsFragment
                    fragment?.removeItem(videoId)
                }
                setFragmentResult(
                    VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    bundleOf(IS_VIDEO_WATCHED to true)
                )
            }

            VideoBottomSheetItem.DontRecommendChannel -> {
                val key = channelKey(streamItem)
                if (key.isNotBlank()) {
                    PreferenceHelper.blockChannel(key, streamItem.uploaderName)
                    activity?.findViewById<View>(android.R.id.content)?.let { anchor ->
                        showChannelBlockedSnackbar(anchor, key, streamItem.uploaderName)
                    }
                }
            }

            VideoBottomSheetItem.MarkAsUnwatched -> {
                withContext(Dispatchers.IO) {
                    try {
                        UserDataRepositoryHelper.userDataRepository.removeFromWatchHistory(
                            videoId
                        )
                    } catch (e: Exception) {
                        context?.toastFromMainDispatcher(e.message.orEmpty())
                    }
                }
                setFragmentResult(
                    VIDEO_OPTIONS_SHEET_REQUEST_KEY,
                    bundleOf(IS_VIDEO_WATCHED to false)
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        streamItem = arguments?.parcelable(IntentData.streamItem)!!
        val playlistId = arguments?.getString(IntentData.playlistId)

        val videoId = streamItem.url?.toID() ?: return

        setTitle(streamItem.title)

        val baseOptions = buildList {
            add(VideoBottomSheetItem.AddToPlaylist)
            if (!streamItem.isLive) add(VideoBottomSheetItem.Download)
            add(VideoBottomSheetItem.Share)
            add(VideoBottomSheetItem.DontRecommendChannel)
        }

        fun submitOptions(options: List<VideoBottomSheetItem>) {
            val snapshot = options.toList()
            setItems(snapshot) { which ->
                val option = snapshot.getOrNull(which) ?: return@setItems
                onOptionSelect(option, videoId, playlistId)
            }
        }

        val isCurrentVideo = PlayingQueue.getCurrent()?.url?.toID() == videoId
        if (isCurrentVideo) {
            submitOptions(baseOptions)
        } else {
            // Show synchronous options immediately to avoid an empty/scrambled menu while
            // watch-history state is loaded asynchronously.
            submitOptions(buildSyncOptionsForNotActivePlayback() + baseOptions)
            getWatchHistoryOptionsForNotActivePlayback(videoId) { watchOptions ->
                if (!isAdded) return@getWatchHistoryOptionsForNotActivePlayback
                if (watchOptions.isEmpty()) return@getWatchHistoryOptionsForNotActivePlayback
                submitOptions(buildSyncOptionsForNotActivePlayback() + watchOptions + baseOptions)
            }
        }

        super.onCreate(savedInstanceState)
    }

    private fun buildSyncOptionsForNotActivePlayback(): List<VideoBottomSheetItem> = buildList {
        add(VideoBottomSheetItem.PlayOnBackground)

        // Check whether the player is running and add queue options
        if (PlayingQueue.isNotEmpty() && PlayingQueue.queueMode == PlayingQueueMode.ONLINE) {
            add(VideoBottomSheetItem.PlayNext)
            add(VideoBottomSheetItem.AddToQueue)
        }
    }

    private fun getWatchHistoryOptionsForNotActivePlayback(
        videoId: String,
        onOptionsList: (List<VideoBottomSheetItem>) -> Unit
    ) {
        if (!PlayerHelper.watchPositionsAny && !PlayerHelper.watchHistoryEnabled) return

        // show the mark as watched or unwatched option if watch positions are enabled
        lifecycleScope.launch(Dispatchers.IO) {
            val watchHistoryEntry =
                UserDataRepositoryHelper.userDataRepository.getFromWatchHistory(videoId)

            val optionsList = buildList {
                if (watchHistoryEntry != null) {
                    add(VideoBottomSheetItem.MarkAsUnwatched)
                }

                if (watchHistoryEntry?.metadata?.finished != true) {
                    add(VideoBottomSheetItem.MarkAsWatched)
                }
            }

            withContext(Dispatchers.Main) {
                onOptionsList(optionsList)
            }
        }
    }

    companion object {
        const val VIDEO_OPTIONS_SHEET_REQUEST_KEY = "video_options_sheet_request_key"
        const val IS_VIDEO_WATCHED = "isVideoWatched"
    }
}

/** Confirms a channel block with an undo action that unblocks it again. */
fun showChannelBlockedSnackbar(
    anchor: View,
    channelKey: String,
    channelName: String?,
    onUndo: () -> Unit = { PreferenceHelper.unblockChannel(channelKey) }
) {
    val context = anchor.context
    val displayName = channelName?.takeIf { it.isNotBlank() } ?: channelKey
    Snackbar
        .make(anchor, context.getString(R.string.channel_blocked, displayName), Snackbar.LENGTH_LONG)
        .setDuration(10_000)
        .setAction(R.string.undo) { onUndo() }
        .show()
}
