package io.github.theioihub.ytuber.ui.fragments

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.LiveChatClient
import io.github.theioihub.ytuber.api.LiveChatMessage
import io.github.theioihub.ytuber.api.mergeLiveChatMessages
import io.github.theioihub.ytuber.databinding.FragmentLiveChatBinding
import io.github.theioihub.ytuber.ui.adapters.LiveChatAdapter
import io.github.theioihub.ytuber.ui.models.CommentsViewModel
import io.github.theioihub.ytuber.ui.sheets.CommentsSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Live chat for streams, shown in the comments sheet instead of standard
 * comments (which are empty while a stream is live). Polls the innertube
 * live-chat continuation while started; autoscrolls only while the user is
 * at the bottom, so scrolling up pauses following new messages.
 */
class LiveChatFragment : Fragment(R.layout.fragment_live_chat) {
    private var _binding: FragmentLiveChatBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CommentsViewModel by activityViewModels()
    private val liveChatAdapter = LiveChatAdapter()

    private var messages: List<LiveChatMessage> = emptyList()
    private var atBottom = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentLiveChatBinding.bind(view)

        (parentFragment as? CommentsSheet)?.updateFragmentInfo(
            false,
            getString(R.string.live_chat)
        )

        binding.liveChatRV.layoutManager = LinearLayoutManager(requireContext())
        binding.liveChatRV.adapter = liveChatAdapter
        binding.liveChatRV.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                atBottom = !recyclerView.canScrollVertically(1)
            }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                pollLoop()
            }
        }
    }

    private suspend fun pollLoop() {
        val binding = _binding ?: return
        val videoId = viewModel.videoIdLiveData.value ?: return

        binding.progress.isVisible = true
        binding.errorTV.isVisible = false

        var continuation = try {
            LiveChatClient.fetchInitialContinuation(videoId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (continuation == null) {
            binding.progress.isVisible = false
            binding.errorTV.isVisible = true
            return
        }

        while (true) {
            try {
                val current = continuation ?: break
                val result = LiveChatClient.poll(current)
                val next = result.continuation ?: break
                continuation = next
                binding.progress.isVisible = false
                if (result.messages.isNotEmpty()) {
                    messages = mergeLiveChatMessages(messages, result.messages)
                    val shouldScroll = atBottom
                    liveChatAdapter.submitList(messages) {
                        if (shouldScroll && messages.isNotEmpty()) {
                            binding.liveChatRV.scrollToPosition(messages.lastIndex)
                        }
                    }
                }
                delay(next.timeoutMs.coerceIn(1000L, 30_000L))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                delay(5000L)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
