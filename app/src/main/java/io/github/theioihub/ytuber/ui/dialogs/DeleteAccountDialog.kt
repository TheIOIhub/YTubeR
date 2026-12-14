package io.github.theioihub.ytuber.ui.dialogs

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import io.github.theioihub.ytuber.BuildConfig
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.DialogDeleteAccountBinding
import io.github.theioihub.ytuber.extensions.TAG
import io.github.theioihub.ytuber.extensions.toastFromMainDispatcher
import io.github.theioihub.ytuber.repo.UserDataRepositoryHelper
import io.github.theioihub.ytuber.ui.preferences.DataManagementSettings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DeleteAccountDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogDeleteAccountBinding.inflate(layoutInflater)

        lifecycleScope.launch {
            @Suppress("DEPRECATION")
            val oidcDeleteUrl = runCatching {
                withContext(Dispatchers.IO) {
                    UserDataRepositoryHelper.userDataRepository.getOidcDeleteAccountUrl("${BuildConfig.APPLICATION_ID}://delete_callback")
                }
            }.getOrNull() ?: return@launch

            binding.oidcLogin.isVisible = true
            binding.oidcLogin.setOnClickListener {
                val intent = Intent().apply {
                    action = Intent.ACTION_VIEW
                    data = oidcDeleteUrl.toUri()
                }
                activity?.startActivity(intent)
                dismiss()
            }
        }

        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .setTitle(R.string.deleteAccount)
            .setPositiveButton(R.string.deleteAccount, null)
            .setNegativeButton(R.string.cancel, null)
            .show()
            .apply {
                getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                    requireDialog().hide()

                    val password = binding.deletePassword.text?.toString()
                    if (password.isNullOrEmpty()) {
                        Toast.makeText(context, R.string.empty, Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }

                    lifecycleScope.launch {
                        deleteAccount(password)
                        dismiss()
                    }
                }
            }
    }

    private suspend fun deleteAccount(password: String) {
        val context = requireContext()

        try {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                UserDataRepositoryHelper.userDataRepository.deleteAccount(password)
            }
        } catch (e: Exception) {
            Log.e(TAG(), e.toString())
            context.toastFromMainDispatcher(e.message.orEmpty())
            return
        }
        Toast.makeText(context, R.string.success, Toast.LENGTH_SHORT).show()

        setFragmentResult(
            DataManagementSettings.INSTANCE_DIALOG_REQUEST_KEY,
            bundleOf(IntentData.logoutTask to true)
        )
    }
}
