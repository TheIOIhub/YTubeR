package io.github.theioihub.ytuber.ui.fragments

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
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
import io.github.theioihub.ytuber.api.webauth.WebAuthStore
import io.github.theioihub.ytuber.databinding.FragmentLiveChatBinding
import io.github.theioihub.ytuber.ui.adapters.LiveChatAdapter
import io.github.theioihub.ytuber.ui.dialogs.WebChatAuthDialog
import io.github.theioihub.ytuber.ui.models.CommentsViewModel
import io.github.theioihub.ytuber.ui.sheets.CommentsSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private var channelId: String? = null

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

        updateAuthUi()

        binding.btnSignInChat.setOnClickListener {
            WebChatAuthDialog().show(childFragmentManager, "web_chat_auth")
        }
        childFragmentManager.setFragmentResultListener(WebChatAuthDialog.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            if (bundle.getBoolean(WebChatAuthDialog.RESULT_LOGGED_IN, false)) {
                updateAuthUi()
            }
        }

        binding.btnSendChat.setOnClickListener { sendCurrentMessage() }
        binding.chatMessageInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendCurrentMessage()
                true
            } else {
                false
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                pollLoop()
            }
        }
    }

    private fun updateAuthUi() {
        val loggedIn = WebAuthStore.isLoggedIn()
        _binding?.chatInputRow?.isVisible = loggedIn
        _binding?.btnSignInChat?.isVisible = !loggedIn
    }

    private fun sendCurrentMessage() {
        val binding = _binding ?: return
        val messageText = binding.chatMessageInput.text?.toString()?.trim().orEmpty()
        if (messageText.isEmpty()) return

        val cookie = WebAuthStore.getCookieHeader()
        if (cookie == null || !WebAuthStore.isLoggedIn()) {
            Toast.makeText(requireContext(), R.string.chat_not_signed_in, Toast.LENGTH_SHORT).show()
            updateAuthUi()
            return
        }

        val channelId = channelId
        if (channelId == null) {
            Toast.makeText(
                requireContext(),
                getString(R.string.chat_send_failed, "missing channel id"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val videoId = viewModel.videoIdLiveData.value
        if (videoId == null) {
            Toast.makeText(
                requireContext(),
                getString(R.string.chat_send_failed, "missing video id"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        setSending(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LiveChatClient.sendMessage(videoId, channelId, messageText, cookie)
                }
                _binding?.chatMessageInput?.text?.clear()
                Toast.makeText(requireContext(), R.string.chat_message_sent, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAuthFailure(e)) {
                    WebAuthStore.clear()
                    updateAuthUi()
                }
                Toast.makeText(
                    requireContext(),
                    getString(R.string.chat_send_failed, e.message.orEmpty()),
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                setSending(false)
            }
        }
    }

    private fun setSending(sending: Boolean) {
        _binding?.btnSendChat?.isEnabled = !sending
        _binding?.chatMessageInput?.isEnabled = !sending
    }

    private fun isAuthFailure(e: Exception): Boolean {
        val msg = e.message.orEmpty()
        return msg.contains("Missing SAPISID", ignoreCase = true) ||
            msg.contains("HTTP 401", ignoreCase = true) ||
            msg.contains("UNAUTHENTICATED", ignoreCase = true) ||
            msg.contains("LOGIN_REQUIRED", ignoreCase = true)
    }

    private suspend fun pollLoop() {
        val binding = _binding ?: return
        val videoId = viewModel.videoIdLiveData.value ?: return

        binding.progress.isVisible = true
        binding.errorTV.isVisible = false

        var continuation = try {
            val bootstrap = LiveChatClient.fetchInitialBootstrap(videoId)
            channelId = bootstrap?.channelId
            bootstrap?.continuation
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
