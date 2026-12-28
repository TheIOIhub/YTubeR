package io.github.theioihub.ytuber.ui.fragments

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.MediaServiceRepository
import io.github.theioihub.ytuber.api.ReelShortsFetcher
import io.github.theioihub.ytuber.api.SubscriptionHelper
import io.github.theioihub.ytuber.api.channelKey
import io.github.theioihub.ytuber.api.filterBlockedChannels
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.databinding.FragmentShortsBinding
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.extensions.updateParameters
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.helpers.PlayerHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.util.DefaultTrackSelectorWithAudioQualitySupport
import java.util.Locale
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItem
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItemTitle
import io.github.theioihub.ytuber.parcelable.PlayerData
import io.github.theioihub.ytuber.ui.adapters.ShortsPagerAdapter
import io.github.theioihub.ytuber.ui.models.ShortsViewModel
import io.github.theioihub.ytuber.ui.models.shortsStartIndex
import io.github.theioihub.ytuber.ui.sheets.BaseBottomSheet
import io.github.theioihub.ytuber.ui.sheets.showChannelBlockedSnackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether an async attach may proceed: the requested page must still be
 * the pager's current page, the token must be the latest load, and the
 * fragment lifecycle must be at least started.
 */
fun shouldAttachShortsPage(
    requestedPosition: Int,
    currentPosition: Int,
    token: Int,
    currentToken: Int,
    isStarted: Boolean
): Boolean = requestedPosition == currentPosition && token == currentToken && isStarted

/**
 * Audio language the shorts player should prefer: the language persisted
 * from the in-player audio picker when set, otherwise the device language
 * (e.g. a Ukrainian dubbed track on a Ukrainian device).
 */
fun resolveShortsAudioLanguage(persisted: String?, deviceLanguage: String): String =
    persisted?.takeIf { it.isNotBlank() } ?: deviceLanguage

/**
 * Full-screen Shorts player feed: a vertical ViewPager2 of full-screen
 * pages sharing one ExoPlayer that is re-parented into the selected page.
 */
class ShortsFragment : Fragment(R.layout.fragment_shorts), ShortsPagerAdapter.Callbacks {
    private var _binding: FragmentShortsBinding? = null
    private val binding get() = _binding!!

    // Activity-scoped so the aggregated list fetched for the home shelf is
    // reused here instead of loading the seed channels a second time.
    private val shortsViewModel: ShortsViewModel by activityViewModels()
    private val shortsAdapter = ShortsPagerAdapter(this)

    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelectorWithAudioQualitySupport? = null
    private var playerView: PlayerView? = null
    private var loadJob: Job? = null
    private var loadToken = 0
    private var playbackStarted = false
    private var userPaused = false
    private var currentVideoId: String? = null
    private var refreshInFlight = false
    private val streamsCache = mutableMapOf<String, Streams>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentShortsBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)
        applyFullscreenMode(PlayerHelper.autoFullscreenShortsEnabled)

        // Same factory as the playback service player: a plain ExoPlayer
        // stalls on SABR streams (attestation/format selection), the
        // app-configured player does not.
        val selector = DefaultTrackSelectorWithAudioQualitySupport(requireContext())
        trackSelector = selector
        // Prefer the persisted shorts audio language (in-player picker), else
        // the device language, so a dubbed track in that language (e.g.
        // Ukrainian) is selected whenever the streams offer one.
        selector.updateParameters {
            setPreferredAudioLanguages(
                resolveShortsAudioLanguage(
                    PreferenceHelper.getString(PreferenceKeys.SHORTS_AUDIO_LANGUAGE, ""),
                    Locale.getDefault().language
                )
            )
            setPreferredAudioRoleFlags(
                PreferenceHelper.getInt(PreferenceKeys.SHORTS_AUDIO_ROLE_FLAGS, 0)
            )
        }
        val exoPlayer = PlayerHelper.createPlayer(requireContext(), selector)
        exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                val holder = findHolder(binding.shortsPager.currentItem) ?: return
                holder.binding.progressBar.isVisible = state == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                currentVideoId?.let { streamsCache.remove(it) }
                player?.clearMediaItems()
                findHolder(binding.shortsPager.currentItem)?.binding?.progressBar?.isVisible = false
            }
        })
        player = exoPlayer

        val viewPlayer = PlayerView(requireContext()).apply {
            useController = false
            // The window flag (onStart) is the primary mechanism; this keeps
            // the screen on even across the view's re-parenting between pages.
            keepScreenOn = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            this.player = exoPlayer
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                    userPaused = true
                } else {
                    exoPlayer.play()
                    userPaused = false
                }
            }
        }
        playerView = viewPlayer

        binding.shortsPager.orientation = ViewPager2.ORIENTATION_VERTICAL
        binding.shortsPager.offscreenPageLimit = 1
        binding.shortsPager.adapter = shortsAdapter
        binding.shortsPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                playPage(position)
                if (position >= shortsAdapter.itemCount - 3) {
                    shortsViewModel.loadMore()
                }
            }
        })

        shortsViewModel.shorts.observe(viewLifecycleOwner) { items ->
            val visibleItems = filterBlockedChannels(
                items.orEmpty(),
                PreferenceHelper.getBlockedChannelKeys()
            )
            // Evaluate the empty state after the async diff is committed, so
            // the "unavailable" text never overlays actually-playing content.
            shortsAdapter.submitList(visibleItems) { updateEmptyState() }
            if (visibleItems.isNotEmpty() && !playbackStarted) {
                // Start at the short tapped on the home screen when one was
                // requested, otherwise at the first item of the feed.
                val startIndex = shortsStartIndex(
                    visibleItems,
                    shortsViewModel.consumePendingStartShort()
                )
                playbackStarted = true
                binding.shortsPager.setCurrentItem(startIndex, false)
                binding.shortsPager.post { playPage(startIndex) }
            }
        }
        binding.refreshLayout.setOnChildScrollUpCallback { _, child ->
            child?.canScrollVertically(-1) ?: false
        }
        binding.refreshLayout.setOnRefreshListener {
            streamsCache.clear()
            loadToken++
            loadJob?.cancel()
            player?.pause()
            player?.clearMediaItems()
            userPaused = false
            refreshInFlight = true
            playbackStarted = false
            shortsViewModel.loadShorts(force = true)
        }

        shortsViewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.progress.isVisible = isLoading
            if (refreshInFlight) {
                binding.refreshLayout.isRefreshing = isLoading
                if (!isLoading) refreshInFlight = false
            }
            updateEmptyState()
        }
    }

    override fun onStart() {
        super.onStart()
        // Keep the screen on for as long as the Shorts tab is open (even
        // while a short is paused), cleared in onStop.
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        applyFullscreenMode(PlayerHelper.autoFullscreenShortsEnabled)
        shortsViewModel.loadShorts()
        if (!userPaused) {
            if (playbackStarted && player?.currentMediaItem == null && shortsAdapter.itemCount > 0) {
                playPage(binding.shortsPager.currentItem)
            } else {
                player?.play()
            }
        }
    }

    override fun onStop() {
        loadToken++
        loadJob?.cancel()
        player?.pause()
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyFullscreenMode(false)
        super.onStop()
    }


    override fun onDestroyView() {
        loadToken++
        loadJob?.cancel()
        playerView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        player?.release()
        player = null
        trackSelector = null
        playerView = null
        playbackStarted = false
        applyFullscreenMode(false)
        super.onDestroyView()
        _binding = null
    }

    private fun applyFullscreenMode(enabled: Boolean) {
        val window = activity?.window ?: return
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun findHolder(position: Int): ShortsPagerAdapter.ShortPagerViewHolder? =
        (binding.shortsPager.getChildAt(0) as? RecyclerView)
            ?.findViewHolderForAdapterPosition(position) as? ShortsPagerAdapter.ShortPagerViewHolder

    private fun playPage(position: Int) {
        val binding = _binding ?: return
        if (position !in 0 until shortsAdapter.itemCount) return
        val item = shortsAdapter.currentList.getOrNull(position) ?: return
        val videoId = item.url.orEmpty().toID()
        // Bias the next fresh reel sequence towards what was actually watched.
        PreferenceHelper.putShortsSeedId(videoId)
        val token = ++loadToken
        currentVideoId = videoId
        // Stop the previous short immediately: its audio must never play
        // under the new page while the next stream loads (or fails).
        player?.pause()
        player?.clearMediaItems()
        userPaused = false

        val holder = findHolder(position) ?: run {
            binding.shortsPager.post {
                if (position == binding.shortsPager.currentItem) playPage(position)
            }
            return
        }

        val container = holder.binding.playerContainer
        val attachedView = playerView ?: return
        (attachedView.parent as? ViewGroup)?.removeView(attachedView)
        // Force the surface to be recreated for the new page: a PlayerView
        // re-parented between pager pages can otherwise stay black while
        // audio keeps playing (observed on the first page).
        attachedView.player = null
        container.addView(attachedView)
        attachedView.player = player

        updateSubscribeButton(item, holder, token)
        holder.binding.progressBar.isVisible = true

        // Reuse streams already fetched while enriching the feed page.
        val cached = streamsCache[videoId]
            ?: ReelShortsFetcher.getCachedStreams(videoId)?.also { streamsCache[videoId] = it }
        if (cached != null) {
            attachSource(cached, videoId, token, holder, position)
            return
        }

        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val streams = withContext(Dispatchers.IO) {
                runCatching { MediaServiceRepository.instance.getStreams(videoId) }.getOrNull()
            }
            if (token != loadToken) return@launch
            holder.binding.progressBar.isVisible = false
            if (streams == null) return@launch
            streamsCache[videoId] = streams
            attachSource(streams, videoId, token, holder, position)
            preloadNext(position)
        }
    }

    private fun attachSource(
        streams: Streams,
        videoId: String,
        token: Int,
        holder: ShortsPagerAdapter.ShortPagerViewHolder,
        position: Int
    ) {
        if (!shouldAttachShortsPage(
                position,
                _binding?.shortsPager?.currentItem ?: -1,
                token,
                loadToken,
                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            )
        ) return
        holder.binding.progressBar.isVisible = false
        val source = runCatching {
            buildShortsMediaSource(requireContext(), videoId, streams)
        }.getOrNull() ?: run {
            streamsCache.remove(videoId)
            return
        }
        player?.apply {
            setMediaSource(source)
            prepare()
            play()
        }
    }

    private fun preloadNext(position: Int) {
        if (position + 1 >= shortsAdapter.itemCount) return
        val nextId = shortsAdapter.currentList.getOrNull(position + 1)?.url.orEmpty().toID()
        ReelShortsFetcher.getCachedStreams(nextId)?.let { streamsCache[nextId] = it }
        if (nextId in streamsCache) return
        viewLifecycleOwner.lifecycleScope.launch {
            val streams = withContext(Dispatchers.IO) {
                runCatching { MediaServiceRepository.instance.getStreams(nextId) }.getOrNull()
            }
            if (streams != null) streamsCache[nextId] = streams
        }
    }

    private fun updateSubscribeButton(
        item: StreamItem,
        holder: ShortsPagerAdapter.ShortPagerViewHolder,
        token: Int
    ) {
        val channelId = item.uploaderUrl.orEmpty().toID()
        if (channelId.isBlank()) return
        viewLifecycleOwner.lifecycleScope.launch {
            val subscribed = withContext(Dispatchers.IO) {
                runCatching { SubscriptionHelper.isSubscribed(channelId) }.getOrDefault(false)
            }
            if (token != loadToken) return@launch
            holder.binding.subscribeBtn.setText(
                if (subscribed == true) R.string.unsubscribe else R.string.subscribe
            )
        }
    }

    private fun updateEmptyState() {
        val isLoading = shortsViewModel.isLoading.value == true
        binding.emptyText.isVisible = !isLoading && shortsAdapter.itemCount == 0
    }

    // Like visuals are toggled by the adapter itself; no account API exists
    // in this codebase, so there is nothing to persist for likes. Dislike is
    // the explicit negative signal: don't recommend this channel again.
    override fun onLikeClick(item: StreamItem) = Unit

    override fun onDislikeClick(item: StreamItem) {
        val key = channelKey(item)
        if (key.isNotBlank()) blockChannelFromShorts(item, key)
    }

    override fun onSettingsClick(item: StreamItem) {
        val key = channelKey(item)
        val items = mutableListOf<BottomSheetItem>()
        val actions = mutableListOf<() -> Unit>()

        items += BottomSheetItem(
            BottomSheetItemTitle.StringResource(R.string.audio_track),
            R.drawable.ic_volume_up
        )
        actions += { showAudioTrackSheet(item) }

        val autoFullscreenEnabled = PlayerHelper.autoFullscreenShortsEnabled
        items += BottomSheetItem(
            BottomSheetItemTitle.StringResource(R.string.auto_fullscreen_shorts),
            if (autoFullscreenEnabled) R.drawable.ic_done else R.drawable.ic_fullscreen
        )
        actions += {
            val enabled = !PlayerHelper.autoFullscreenShortsEnabled
            PreferenceHelper.putBoolean(PreferenceKeys.AUTO_FULLSCREEN_SHORTS, enabled)
            applyFullscreenMode(enabled)
        }

        if (key.isNotBlank()) {
            items += BottomSheetItem(
                BottomSheetItemTitle.StringResource(R.string.dont_recommend_channel),
                R.drawable.ic_eye_crossed_out
            )
            actions += { blockChannelFromShorts(item, key) }
        }

        val baseBottomSheet = BaseBottomSheet()
        baseBottomSheet.setTitle(getString(R.string.settings))
        baseBottomSheet.setItems(items) { index -> actions[index]() }
        baseBottomSheet.show(childFragmentManager)
    }

    private fun blockChannelFromShorts(item: StreamItem, key: String) {
        val binding = _binding ?: return
        PreferenceHelper.blockChannel(key, item.uploaderName)

        val previousItems = shortsAdapter.currentList.toList()
        val currentPosition = binding.shortsPager.currentItem
        val filteredItems = filterBlockedChannels(previousItems, setOf(key))
        shortsAdapter.submitList(filteredItems) {
            if (filteredItems.isEmpty()) {
                playbackStarted = false
                player?.pause()
                player?.clearMediaItems()
                updateEmptyState()
            } else {
                val position = minOf(currentPosition, filteredItems.size - 1).coerceAtLeast(0)
                binding.shortsPager.setCurrentItem(position, false)
                binding.shortsPager.post { playPage(position) }
            }
        }

        showChannelBlockedSnackbar(binding.root, key, item.uploaderName) {
            PreferenceHelper.unblockChannel(key)
            shortsAdapter.submitList(previousItems) {
                val position = minOf(currentPosition, previousItems.size - 1).coerceAtLeast(0)
                binding.shortsPager.setCurrentItem(position, false)
                binding.shortsPager.post { playPage(position) }
            }
        }
    }

    private fun showAudioTrackSheet(item: StreamItem) {
        val exoPlayer = player ?: return
        val selector = trackSelector ?: return
        val context = requireContext()

        val audioLanguagesAndRoleFlags =
            PlayerHelper.getAudioLanguagesAndRoleFlagsFromTrackGroups(
                exoPlayer.currentTracks.groups,
                false
            )
        val baseBottomSheet = BaseBottomSheet()
        baseBottomSheet.setTitle(getString(R.string.audio_track))

        if (audioLanguagesAndRoleFlags.isEmpty() || (audioLanguagesAndRoleFlags.size == 1 &&
                    audioLanguagesAndRoleFlags[0].first == null &&
                    !PlayerHelper.haveAudioTrackRoleFlagSet(
                        audioLanguagesAndRoleFlags[0].second
                    ))
        ) {
            // Single unlabelled track: nothing to choose between.
            baseBottomSheet.setSimpleItems(
                listOf(getString(R.string.default_or_unknown_audio_track)),
                preselectedItem = getString(R.string.default_or_unknown_audio_track),
                listener = null
            )
        } else {
            // Same ordering as the regular player's audio track picker.
            val sortedAudioTracks = audioLanguagesAndRoleFlags.sortedBy { it.second }
            val currentTrack = PlayerHelper.getAudioLanguagesAndRoleFlagsFromTrackGroups(
                exoPlayer.currentTracks.groups,
                true
            ).firstOrNull()
            baseBottomSheet.setSimpleItems(
                sortedAudioTracks.map {
                    PlayerHelper.getAudioTrackNameFromFormat(context, it)
                },
                preselectedItem = currentTrack?.let {
                    PlayerHelper.getAudioTrackNameFromFormat(context, it)
                }
            ) { index ->
                val selectedAudioFormat = sortedAudioTracks[index]
                selector.updateParameters {
                    setPreferredAudioLanguage(selectedAudioFormat.first)
                    setPreferredAudioRoleFlags(selectedAudioFormat.second)
                }
                // Remember the choice for the following shorts.
                PreferenceHelper.putString(
                    PreferenceKeys.SHORTS_AUDIO_LANGUAGE,
                    selectedAudioFormat.first.orEmpty()
                )
                PreferenceHelper.putInt(
                    PreferenceKeys.SHORTS_AUDIO_ROLE_FLAGS,
                    selectedAudioFormat.second
                )
            }
        }

        baseBottomSheet.show(childFragmentManager)
    }

    override fun onCommentClick(item: StreamItem) {
        // The watch page is an overlay above this fragment (not a nav
        // destination), so onStop will not fire: pause explicitly and
        // remember the tap so returning does not auto-resume over it.
        player?.pause()
        userPaused = true
        NavigationHelper.navigateVideo(requireContext(), PlayerData(item.url.orEmpty().toID()))
    }

    override fun onShareClick(item: StreamItem) {
        val videoId = item.url.orEmpty().toID()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/watch?v=$videoId")
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share)))
    }

    override fun onSubscribeClick(item: StreamItem) {
        val channelId = item.uploaderUrl.orEmpty().toID()
        if (channelId.isBlank()) return
        val position = binding.shortsPager.currentItem
        viewLifecycleOwner.lifecycleScope.launch {
            val subscribed = withContext(Dispatchers.IO) {
                runCatching {
                    if (SubscriptionHelper.isSubscribed(channelId) == true) {
                        SubscriptionHelper.unsubscribe(channelId)
                        false
                    } else {
                        SubscriptionHelper.subscribe(
                            channelId,
                            item.uploaderName.orEmpty(),
                            item.uploaderAvatar,
                            item.uploaderVerified == true
                        )
                        true
                    }
                }.getOrDefault(false)
            }
            findHolder(position)?.binding?.subscribeBtn?.setText(
                if (subscribed) R.string.unsubscribe else R.string.subscribe
            )
        }
    }

    override fun onChannelClick(item: StreamItem) {
        NavigationHelper.navigateChannel(requireContext(), item.uploaderUrl)
    }
}
