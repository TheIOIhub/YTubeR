package io.github.theioihub.ytuber.ui.fragments

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.commit
import androidx.fragment.app.replace
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.paging.LoadState
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.tvauth.TvAuthException
import io.github.theioihub.ytuber.api.tvauth.TvAuthStore
import io.github.theioihub.ytuber.api.tvauth.TvInnertubeClient
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.FragmentCommentsBinding
import io.github.theioihub.ytuber.extensions.formatShort
import io.github.theioihub.ytuber.extensions.toastFromMainDispatcher
import io.github.theioihub.ytuber.extensions.toastFromMainThread
import io.github.theioihub.ytuber.helpers.NavigationHelper
import io.github.theioihub.ytuber.ui.adapters.CommentsPagingAdapter
import io.github.theioihub.ytuber.ui.models.CommentsViewModel
import io.github.theioihub.ytuber.ui.sheets.CommentsSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class CommentsMainFragment : Fragment(R.layout.fragment_comments) {

    private val viewModel: CommentsViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val binding = FragmentCommentsBinding.bind(view)
        val layoutManager = LinearLayoutManager(requireContext())
        binding.commentsRV.layoutManager = layoutManager

        val commentsSheet = parentFragment as? CommentsSheet
        commentsSheet?.binding?.btnScrollToTop?.setOnClickListener {
            // scroll back to the top / first comment
            layoutManager.startSmoothScroll(LinearSmoothScroller(view.context).also {
                it.targetPosition = POSITION_START
            })
            viewModel.setCommentsPosition(POSITION_START)
        }

        binding.commentsRV.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return

                val firstVisiblePosition = layoutManager.findFirstVisibleItemPosition()
                viewModel.setCommentsPosition(firstVisiblePosition)
            }
        })

        commentsSheet?.updateFragmentInfo(false, getString(R.string.comments))

        val commentPagingAdapter = CommentsPagingAdapter(
            false,
            requireArguments().getString(IntentData.channelAvatar),
            handleLink = {
                setFragmentResult(
                    CommentsSheet.HANDLE_LINK_REQUEST_KEY,
                    bundleOf(IntentData.url to it),
                )
            },
            saveToClipboard = { comment ->
                viewModel.saveToClipboard(view.context, comment)
            },
            navigateToChannel = { comment ->
                NavigationHelper.navigateChannel(view.context, comment.commentorUrl)
                setFragmentResult(CommentsSheet.DISMISS_SHEET_REQUEST_KEY, Bundle.EMPTY)
            },
            navigateToReplies = { comment, channelAvatar ->
                if (comment.repliesPage != null) {
                    val args = bundleOf(
                        IntentData.videoId to viewModel.videoIdLiveData.value,
                        IntentData.comment to comment,
                        IntentData.channelAvatar to channelAvatar
                    )
                    parentFragmentManager.commit {
                        viewModel.setLastOpenedCommentRepliesId(comment.commentId)
                        replace<CommentsRepliesFragment>(R.id.commentFragContainer, args = args)
                        addToBackStack(null)
                    }
                }
            },
        )
        binding.commentsRV.adapter = commentPagingAdapter

        setupCommentInput(
            binding,
            post = { text ->
                TvInnertubeClient.createComment(
                    viewModel.videoIdLiveData.value.orEmpty(), text
                )
            },
            onPosted = { commentPagingAdapter.refresh() }
        )

        commentPagingAdapter.addLoadStateListener { loadStates ->
            binding.progress.isVisible = loadStates.refresh is LoadState.Loading

            if (loadStates.append is LoadState.NotLoading && loadStates.append.endOfPaginationReached && commentPagingAdapter.itemCount == 0) {
                binding.errorTV.text = getString(R.string.no_comments_available)
                binding.errorTV.isVisible = true
            }
        }

        viewModel.currentCommentsPosition.observe(viewLifecycleOwner) {
            // hide or show the scroll to top button
            commentsSheet?.binding?.btnScrollToTop?.isVisible = it != 0
        }

        viewModel.commentsLiveData.observe(viewLifecycleOwner) {
            commentPagingAdapter.submitData(lifecycle, it)
        }

        viewModel.commentCountLiveData.observe(viewLifecycleOwner) { commentCount ->
            if (commentCount == null) return@observe

            commentsSheet?.updateFragmentInfo(
                false,
                getString(R.string.comments_count, commentCount.formatShort())
            )
        }
    }

    companion object {
        private const val POSITION_START = 0
    }
}

/**
 * Wires the shared comment input bar (visible only with a connected YouTube
 * account) to [post]. Used by the comments and replies fragments, which
 * share `fragment_comments.xml`. Send disables the bar while in flight;
 * failures surface the server feedback via Toast and keep the typed text.
 */
internal fun Fragment.setupCommentInput(
    binding: FragmentCommentsBinding,
    post: suspend (text: String) -> Unit,
    onPosted: () -> Unit,
    hintRes: Int = R.string.add_comment_hint
) {
    if (!TvAuthStore.isConnected()) return

    binding.commentInputLayout.hint = getString(hintRes)
    binding.commentInputBar.isVisible = true
    // The sheet draws edge-to-edge; keep the bar clear of the system nav bar
    // (with the keyboard up, the window resizes instead — no extra padding).
    ViewCompat.setOnApplyWindowInsetsListener(binding.commentInputBar) { view, insets ->
        val bottom = if (insets.isVisible(WindowInsetsCompat.Type.ime())) {
            0
        } else {
            insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        }
        view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bottom)
        insets
    }

    fun send() {
        val text = binding.commentInput.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return

        binding.btnSendComment.isEnabled = false
        binding.commentInput.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                post(text)
                binding.commentInput.text?.clear()
                binding.root.context.toastFromMainThread(R.string.comment_posted)
                onPosted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TvAuthException) {
                // Internal codes (comment_http_*, not_connected) are not
                // user-readable; server feedback text is shown verbatim.
                val coded = e.error.startsWith("comment_http_") || e.error == "not_connected"
                if (coded) {
                    binding.root.context.toastFromMainThread(R.string.message_send_failed_generic)
                } else {
                    binding.root.context.toastFromMainDispatcher(
                        getString(R.string.message_send_failed, e.error),
                        android.widget.Toast.LENGTH_LONG
                    )
                }
            } catch (e: Exception) {
                val detail = e.message?.takeIf { it.isNotBlank() }
                if (detail != null) {
                    binding.root.context.toastFromMainDispatcher(
                        getString(R.string.message_send_failed, detail),
                        android.widget.Toast.LENGTH_LONG
                    )
                } else {
                    binding.root.context.toastFromMainThread(R.string.message_send_failed_generic)
                }
            } finally {
                binding.btnSendComment.isEnabled = true
                binding.commentInput.isEnabled = true
            }
        }
    }

    binding.btnSendComment.setOnClickListener { send() }
    binding.commentInput.setOnEditorActionListener { _, actionId, _ ->
        if (actionId == EditorInfo.IME_ACTION_SEND) {
            send()
            true
        } else {
            false
        }
    }
}
