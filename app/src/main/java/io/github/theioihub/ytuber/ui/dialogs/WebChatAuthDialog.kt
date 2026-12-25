package io.github.theioihub.ytuber.ui.dialogs

import android.annotation.SuppressLint
import android.app.Dialog
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.webauth.WebAuthStore
import io.github.theioihub.ytuber.api.webauth.extractSapisid
import io.github.theioihub.ytuber.databinding.DialogWebChatAuthBinding

/**
 * WebView sign-in: lets the user log into YouTube and captures the resulting
 * cookie header for web-authenticated live chat actions.
 */
class WebChatAuthDialog : DialogFragment() {

    private var delivered = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogWebChatAuthBinding.inflate(layoutInflater)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.settings.javaScriptEnabled = true
        binding.webView.settings.domStorageEnabled = true
        binding.webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                binding.progress.isVisible = false
                tryCaptureAndFinish(binding)
            }
        }
        binding.webView.loadUrl(LOGIN_URL)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.sign_in_to_youtube)
            .setView(binding.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.done, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                tryCaptureAndFinish(binding)
            }
        }

        return dialog
    }

    private fun tryCaptureAndFinish(binding: DialogWebChatAuthBinding) {
        if (delivered) return
        val cookie = CookieManager.getInstance().getCookie(COOKIE_URL) ?: return
        if (extractSapisid(cookie) == null) return
        WebAuthStore.saveCookieHeader(cookie)
        delivered = true
        setFragmentResult(RESULT_KEY, bundleOf(RESULT_LOGGED_IN to true))
        dismiss()
    }

    override fun onDestroyView() {
        // Binding is dialog-owned; clear webview to avoid leaks.
        (dialog?.findViewById<WebView>(R.id.webView))?.apply {
            stopLoading()
            destroy()
        }
        super.onDestroyView()
    }

    companion object {
        const val RESULT_KEY = "web_chat_auth_result"
        const val RESULT_LOGGED_IN = "logged_in"
        private const val LOGIN_URL = "https://m.youtube.com/"
        private const val COOKIE_URL = "https://www.youtube.com"
    }
}
