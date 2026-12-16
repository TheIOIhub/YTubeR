package io.github.theioihub.ytuber.ui.fragments

import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.widget.Toast
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.PlaylistsHelper
import io.github.theioihub.ytuber.api.obj.Playlists
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.databinding.FragmentLibraryBinding
import io.github.theioihub.ytuber.enums.PlaylistType
import io.github.theioihub.ytuber.enums.WatchHistoryStatus
import io.github.theioihub.ytuber.enums.menuoption.PlayListSortModeBottomSheetItem
import io.github.theioihub.ytuber.extensions.TAG
import io.github.theioihub.ytuber.extensions.ceilHalf
import io.github.theioihub.ytuber.extensions.dpToPx
import io.github.theioihub.ytuber.extensions.toastFromMainDispatcher
import io.github.theioihub.ytuber.helpers.NavBarHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.repo.UserDataRepositoryHelper
import io.github.theioihub.ytuber.ui.adapters.PlaylistBookmarkAdapter
import io.github.theioihub.ytuber.ui.adapters.PlaylistsAdapter
import io.github.theioihub.ytuber.ui.adapters.WatchHistoryAdapter
import io.github.theioihub.ytuber.ui.base.DynamicLayoutManagerFragment
import io.github.theioihub.ytuber.ui.dialogs.CreatePlaylistDialog
import io.github.theioihub.ytuber.ui.dialogs.CreatePlaylistDialog.Companion.CREATE_PLAYLIST_DIALOG_REQUEST_KEY
import io.github.theioihub.ytuber.ui.models.CommonPlayerViewModel
import io.github.theioihub.ytuber.ui.sheets.BaseBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryFragment : DynamicLayoutManagerFragment(R.layout.fragment_library) {
    private var _binding: FragmentLibraryBinding? = null
    private val binding get() = _binding!!

    private val commonPlayerViewModel: CommonPlayerViewModel by activityViewModels()

    private val playlistsAdapter = PlaylistsAdapter(PlaylistType.PRIVATE)
    private val playlistBookmarkAdapter = PlaylistBookmarkAdapter()

    // Recent-history preview under the Playlists section; tap opens the video,
    // the section title opens the full history screen.
    private val historyAdapter = WatchHistoryAdapter(
        isVideoDownloaded = { false },
        getWatchPosition = { null },
        onWatchStatusChanged = { _, _ -> }
    )

    override fun setLayoutManagers(gridItems: Int) {
        _binding?.bookmarksRecView?.layoutManager = GridLayoutManager(context, gridItems.ceilHalf())
        _binding?.playlistRecView?.layoutManager = GridLayoutManager(context, gridItems.ceilHalf())
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentLibraryBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        binding.bookmarksRecView.adapter = playlistBookmarkAdapter
        // listen for playlists to become deleted
        playlistsAdapter.registerAdapterDataObserver(object :
            RecyclerView.AdapterDataObserver() {
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                _binding?.nothingHere?.isVisible = playlistsAdapter.itemCount == 0
                _binding?.sortTV?.isVisible = playlistsAdapter.itemCount > 0
                super.onItemRangeRemoved(positionStart, itemCount)
            }
        })
        binding.playlistRecView.adapter = playlistsAdapter

        // listen for the mini player state changing
        commonPlayerViewModel.isMiniPlayerVisible.observe(viewLifecycleOwner) {
            updateFABMargin(it)
        }

        binding.historyRecView.adapter = historyAdapter
        binding.historyRecView.layoutManager = LinearLayoutManager(context)

        // hide watch history button of history disabled
        val watchHistoryEnabled =
            PreferenceHelper.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)
        if (!watchHistoryEnabled) {
            binding.watchHistory.isGone = true
            binding.historyContainer.isGone = true
        } else {
            binding.watchHistory.setOnClickListener {
                findNavController().navigate(R.id.action_libraryFragment_to_watchHistoryFragment)
            }
            binding.historyTitle.setOnClickListener {
                findNavController().navigate(R.id.action_libraryFragment_to_watchHistoryFragment)
            }
        }

        binding.downloads.setOnClickListener {
            findNavController().navigate(R.id.action_libraryFragment_to_downloadsFragment)
        }

        val navBarItems = NavBarHelper.getNavBarItemPreference(requireContext())
        if (navBarItems.any { (itemId, isVisible) -> isVisible && itemId == R.id.downloadsFragment }) {
            binding.downloads.isGone = true
        }

        fetchPlaylists()
        initBookmarks()
        fetchHistoryPreview()

        binding.playlistRefresh.isEnabled = true
        binding.playlistRefresh.setOnRefreshListener {
            fetchPlaylists()
            initBookmarks()
            fetchHistoryPreview()
        }

        childFragmentManager.setFragmentResultListener(
            CREATE_PLAYLIST_DIALOG_REQUEST_KEY,
            this
        ) { _, resultBundle ->
            val isPlaylistCreated = resultBundle.getBoolean(IntentData.playlistTask)
            if (isPlaylistCreated) {
                fetchPlaylists()
            }
        }
        binding.createPlaylist.setOnClickListener {
            CreatePlaylistDialog()
                .show(childFragmentManager, CreatePlaylistDialog::class.java.name)
        }

        val sortOptions = listOf(
            PlayListSortModeBottomSheetItem.MostRecent,
            PlayListSortModeBottomSheetItem.MostRecent,
            PlayListSortModeBottomSheetItem.Alphabetic,
            PlayListSortModeBottomSheetItem.AlphabeticReversed
        )

        val sortOptionValues = resources.getStringArray(R.array.playlistSortingOptionsValues)
        val order = PreferenceHelper.getString(
            PreferenceKeys.PLAYLISTS_ORDER,
            sortOptionValues.first()
        )
        val orderIndex = sortOptionValues.indexOf(order)
        binding.sortTV.text = sortOptions.getOrNull(orderIndex)?.title?.getText(requireContext())

        binding.sortTV.setOnClickListener {
            BaseBottomSheet().apply {
                setItems(sortOptions) { index ->
                    binding.sortTV.text = sortOptions[index].title.getText(requireContext())
                    val value = sortOptionValues[index]
                    PreferenceHelper.putString(PreferenceKeys.PLAYLISTS_ORDER, value)
                    fetchPlaylists()
                }
            }.show(childFragmentManager)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onResume() {
        super.onResume()
        // refresh the preview when returning from playback/history screens
        if (_binding != null) fetchHistoryPreview()
    }

    /** Loads the most recent watch-history entries into the Library preview block. */
    private fun fetchHistoryPreview() {
        lifecycleScope.launch {
            val entries = try {
                withContext(Dispatchers.IO) {
                    UserDataRepositoryHelper.userDataRepository.getWatchHistory(
                        pageSize = HISTORY_PREVIEW_SIZE,
                        cursor = null,
                        watchedState = WatchHistoryStatus.ALL
                    ).first
                }
            } catch (e: Exception) {
                Log.e(TAG(), e.toString())
                emptyList()
            }

            val binding = _binding ?: return@launch
            binding.historyContainer.isVisible = entries.isNotEmpty()
            if (entries.isNotEmpty()) {
                historyAdapter.submitList(entries)
            }
        }
    }

    private fun initBookmarks() {
        lifecycleScope.launch {
            val bookmarks = try {
                withContext(Dispatchers.IO) {
                    UserDataRepositoryHelper.userDataRepository.getPlaylistBookmarks()
                }
            } catch (e: Exception) {
                context?.toastFromMainDispatcher(e.message.orEmpty())
                return@launch
            }

            val binding = _binding ?: return@launch

            binding.bookmarksContainer.isVisible = bookmarks.isNotEmpty()
            if (bookmarks.isNotEmpty()) {
                playlistBookmarkAdapter.submitList(bookmarks)
            }
        }
    }

    private fun updateFABMargin(isMiniPlayerVisible: Boolean) {
        // optimize CreatePlaylistFab bottom margin if miniPlayer active
        binding.createPlaylist.updateLayoutParams<MarginLayoutParams> {
            bottomMargin = (if (isMiniPlayerVisible) 64f else 16f).dpToPx()
        }
    }

    private fun fetchPlaylists() {
        _binding?.playlistRefresh?.isRefreshing = true
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                val playlists = try {
                    withContext(Dispatchers.IO) {
                        PlaylistsHelper.getPlaylists()
                    }
                } catch (e: Exception) {
                    Log.e(TAG(), e.toString())
                    Toast.makeText(context, R.string.unknown_error, Toast.LENGTH_SHORT).show()
                    return@repeatOnLifecycle
                }

                val binding = _binding ?: return@repeatOnLifecycle
                binding.playlistRefresh.isRefreshing = false

                // also update playlists recycler when the playlists are empty in order to remove
                // playlists that were removed by the user
                showPlaylists(playlists)
                if (playlists.isEmpty()) {
                    binding.sortTV.isVisible = false
                    binding.nothingHere.isVisible = true
                }
            }
        }
    }

    private companion object {
        const val HISTORY_PREVIEW_SIZE = 5
    }

    private fun showPlaylists(playlists: List<Playlists>) {
        val binding = _binding ?: return

        binding.nothingHere.isGone = true
        binding.sortTV.isVisible = true
        playlistsAdapter.submitList(playlists)
    }
}
