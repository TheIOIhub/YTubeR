package io.github.theioihub.ytuber.ui.dialogs

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.tvauth.TvAuthClient
import io.github.theioihub.ytuber.api.tvauth.TvAuthException
import io.github.theioihub.ytuber.api.tvauth.TvAuthStore
import io.github.theioihub.ytuber.api.tvauth.TvInnertubeClient
import io.github.theioihub.ytuber.databinding.DialogTvAuthBinding
import kotlinx.coroutines.launch

/**
 * TV device-code sign-in: shows the server-returned verification URL and
 * user code, then polls until the user confirms in the browser.
 * Polling lives in the fragment lifecycle scope and stops when the
 * dialog is dismissed or the code expires.
 */
class TvAuthDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogTvAuthBinding.inflate(layoutInflater)
        binding.openPage.isVisible = false
        binding.userCode.isVisible = false

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.youtube_tv_connect)
            .setView(binding.root)
            .setNegativeButton(android.R.string.cancel, null)
            .show()

        lifecycleScope.launch {
            try {
                val (clientId, clientSecret) = TvAuthClient.fetchIdentity()
                val code = TvAuthClient.requestDeviceCode(clientId)

                binding.verificationUrl.text = code.verificationUrl
                binding.userCode.text = code.userCode
                binding.userCode.isVisible = true
                // Tap (or long-press) the code to copy it to the clipboard.
                val copyCode = {
                    val clipboard = requireContext()
                        .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText("youtube_tv_code", code.userCode)
                    )
                    Toast.makeText(
                        requireContext(),
                        R.string.youtube_tv_code_copied,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                binding.userCode.setOnClickListener { copyCode() }
                binding.userCode.setOnLongClickListener { copyCode(); true }
                binding.openPage.isVisible = true
                binding.openPage.setOnClickListener {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = code.verificationUrl.toUri()
                    }
                    runCatching { startActivity(intent) }
                }

                val deadline = System.currentTimeMillis() / 1000 + code.expiresIn
                val tokens = TvAuthClient.pollForTokens(
                    clientId = clientId,
                    clientSecret = clientSecret,
                    deviceCode = code.deviceCode,
                    intervalSec = code.interval,
                    deadlineEpochSec = deadline,
                    onPending = { binding.status.text = getString(R.string.youtube_tv_waiting) }
                )

                val refreshToken = tokens.refreshToken
                    ?: throw TvAuthException("missing_refresh_token")
                TvAuthStore.saveRefreshToken(refreshToken)
                TvInnertubeClient.primeAccessToken(tokens)

                setFragmentResult(RESULT_KEY, bundleOf(RESULT_CONNECTED to true))
                dialog.dismiss()
            } catch (e: TvAuthException) {
                binding.progress.isVisible = false
                binding.status.text = getString(R.string.youtube_tv_connect_failed, e.error)
            } catch (e: Exception) {
                binding.progress.isVisible = false
                binding.status.text = getString(
                    R.string.youtube_tv_connect_failed,
                    e.message.orEmpty()
                )
            }
        }

        return dialog
    }

    companion object {
        const val RESULT_KEY = "youtube_tv_auth_result"
        const val RESULT_CONNECTED = "connected"
    }
}
