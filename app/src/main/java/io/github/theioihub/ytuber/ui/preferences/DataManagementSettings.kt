package io.github.theioihub.ytuber.ui.preferences

import android.os.Bundle
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.RetrofitInstance
import io.github.theioihub.ytuber.api.tvauth.TvAuthClient
import io.github.theioihub.ytuber.api.tvauth.TvAuthException
import io.github.theioihub.ytuber.api.tvauth.TvAuthStore
import io.github.theioihub.ytuber.api.tvauth.TvImportRepository
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.db.DatabaseHolder.Database
import io.github.theioihub.ytuber.enums.SyncServerType
import io.github.theioihub.ytuber.extensions.toastFromMainDispatcher
import io.github.theioihub.ytuber.extensions.toastFromMainThread
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.repo.UserDataRepositoryHelper
import io.github.theioihub.ytuber.ui.base.BasePreferenceFragment
import io.github.theioihub.ytuber.ui.dialogs.DeleteAccountDialog
import io.github.theioihub.ytuber.ui.dialogs.LoginDialog
import io.github.theioihub.ytuber.ui.dialogs.LogoutDialog
import io.github.theioihub.ytuber.ui.dialogs.SelectInstanceDialog
import io.github.theioihub.ytuber.ui.dialogs.TvAuthDialog
import io.github.theioihub.ytuber.ui.views.ButtonGroupPreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class DataManagementSettings : BasePreferenceFragment() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.account_settings, rootKey)

        val authInstance = findPreference<ListPreference>(PreferenceKeys.AUTH_INSTANCE)!!

        authInstance.summaryProvider = Preference.SummaryProvider<ListPreference> { preference ->
            preference.value
        }

        authInstance.setOnPreferenceChangeListener { _, _ ->
            RetrofitInstance.apiLazyMgr.reset()
            logoutAndUpdateUI(true)
            true
        }

        val login = findPreference<Preference>(PreferenceKeys.LOGIN_REGISTER)
        val logout = findPreference<Preference>(PreferenceKeys.LOGOUT)
        val deleteAccount = findPreference<Preference>(PreferenceKeys.DELETE_ACCOUNT)

        childFragmentManager.setFragmentResultListener(
            INSTANCE_DIALOG_REQUEST_KEY,
            this
        ) { _, resultBundle ->
            val isLoggedIn = resultBundle.getBoolean(IntentData.loginTask)
            val isLoggedOut = resultBundle.getBoolean(IntentData.logoutTask)
            if (isLoggedIn) {
                toggleAuthAccountActionsUI(true)
            } else if (isLoggedOut) {
                logoutAndUpdateUI(true)
            }
        }

        login?.setOnPreferenceClickListener {
            LoginDialog().show(childFragmentManager, LoginDialog::class.java.name)
            true
        }

        logout?.setOnPreferenceClickListener {
            LogoutDialog().show(childFragmentManager, LogoutDialog::class.java.name)
            true
        }

        deleteAccount?.setOnPreferenceClickListener {
            DeleteAccountDialog()
                .show(childFragmentManager, DeleteAccountDialog::class.java.name)
            true
        }

        findPreference<Preference>(PreferenceKeys.YOUTUBE_TV_CONNECT)
            ?.setOnPreferenceClickListener {
                TvAuthDialog().show(childFragmentManager, TvAuthDialog::class.java.name)
                true
            }

        findPreference<Preference>(PreferenceKeys.YOUTUBE_TV_IMPORT)
            ?.setOnPreferenceClickListener { preference ->
                preference.isEnabled = false
                preference.summary = getString(R.string.youtube_tv_importing)
                val appContext = requireContext().applicationContext
                // Deliberately NOT the fragment lifecycleScope: leaving Settings
                // mid-pull (slow network) must not cancel the import.
                tvImportScope.launch {
                    try {
                        val result = TvImportRepository.pull()
                        val summary = appContext.getString(
                            R.string.youtube_tv_imported,
                            result.channelsImported,
                            result.channelsUpdated,
                            result.historyImported,
                            result.playlistsImported,
                            result.playlistVideosImported
                        )
                        TvAuthStore.setLastImportSummary(summary)
                        appContext.toastFromMainDispatcher(summary)
                    } catch (e: TvAuthException) {
                        val summary = appContext.getString(
                            R.string.youtube_tv_import_failed,
                            e.error
                        )
                        TvAuthStore.setLastImportSummary(summary)
                        appContext.toastFromMainDispatcher(summary)
                    } catch (e: Exception) {
                        val summary = appContext.getString(
                            R.string.youtube_tv_import_failed,
                            e.message.orEmpty()
                        )
                        TvAuthStore.setLastImportSummary(summary)
                        appContext.toastFromMainDispatcher(summary)
                    } finally {
                        if (isAdded) withContextMainToggleTvUi()
                    }
                }
                true
            }

        findPreference<Preference>(PreferenceKeys.YOUTUBE_TV_DISCONNECT)
            ?.setOnPreferenceClickListener {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.youtube_tv_disconnect)
                    .setMessage(R.string.youtube_tv_disconnect_summary)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        lifecycleScope.launch(Dispatchers.IO) {
                            // Best effort revoke; wipe the local token regardless of outcome.
                            TvAuthStore.getRefreshToken()?.let { TvAuthClient.revoke(it) }
                            TvAuthStore.clear()
                            context?.toastFromMainDispatcher(R.string.youtube_tv_disconnected)
                            withContextMainToggleTvUi()
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }

        childFragmentManager.setFragmentResultListener(TvAuthDialog.RESULT_KEY, this) { _, bundle ->
            if (bundle.getBoolean(TvAuthDialog.RESULT_CONNECTED)) {
                context?.toastFromMainThread(R.string.youtube_tv_connected)
                toggleTvAuthUI()
            }
        }
        toggleTvAuthUI()

        val syncServerType = findPreference<ButtonGroupPreference>(PreferenceKeys.SYNC_SERVER_TYPE)!!
        val libretubeSyncServerInstance = findPreference<EditTextPreference>(PreferenceKeys.LIBRETUBE_SYNC_SERVER_URL)!!

        authInstance.isVisible = syncServerType.value == SyncServerType.PIPED.name.lowercase()
        libretubeSyncServerInstance.isVisible = syncServerType.value == SyncServerType.LIBRETUBE.name.lowercase()
        toggleAuthAccountActionsUI(syncServerType.value != SyncServerType.NONE.name.lowercase())
        syncServerType.setOnPreferenceChangeListener { _, newValue ->
            authInstance.isVisible = newValue == SyncServerType.PIPED.name.lowercase()
            libretubeSyncServerInstance.isVisible = newValue == SyncServerType.LIBRETUBE.name.lowercase()

            logoutAndUpdateUI(newValue != SyncServerType.NONE.name.lowercase())
            RetrofitInstance.apiLazyMgr.reset()
            true
        }

        libretubeSyncServerInstance.setOnPreferenceChangeListener { _, newValue ->
            // validate that the input is an actual URL
            if (newValue.toString().toHttpUrlOrNull() == null)  {
                context?.toastFromMainThread(R.string.invalid_url)
                return@setOnPreferenceChangeListener false
            }

            logoutAndUpdateUI(true)
            true
        }

        // clear search history when history is disabled
        val searchHistory = findPreference<Preference>(PreferenceKeys.SEARCH_HISTORY_TOGGLE)
        searchHistory?.onPreferenceChangeListener = { _, newValue ->
            if (!(newValue as Boolean)) {
                lifecycleScope.launch(Dispatchers.IO) { Database.searchHistoryDao().deleteAll() }
            }
            true
        }
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (preference.key == PreferenceKeys.AUTH_INSTANCE) {
            showInstanceSelectionDialog(preference as ListPreference)
        } else {
            super.onDisplayPreferenceDialog(preference)
        }
    }

    override fun onDestroy() {
        @Suppress("DEPRECATION")
        if (UserDataRepositoryHelper.userDataRepository.requiresLogin && PreferenceHelper.getToken().isEmpty()) {
            context?.toastFromMainThread(R.string.missing_auth_falling_back)
            PreferenceHelper.putString(PreferenceKeys.SYNC_SERVER_TYPE, SyncServerType.NONE.name.lowercase())
        }

        super.onDestroy()
    }

    private fun showInstanceSelectionDialog(preference: ListPreference) {
        SelectInstanceDialog()
            .apply {
                arguments = bundleOf(
                    SelectInstanceDialog.SELECT_INSTANCE_TITLE_EXTRA to getString(R.string.auth_instance),
                    SelectInstanceDialog.SELECT_INSTANCE_CURRENT_INSTANCE_API_URL_EXTRA to preference.value
                )
            }
            .show(childFragmentManager, null)
        childFragmentManager.setFragmentResultListener(
            SelectInstanceDialog.SELECT_INSTANCE_RESULT_KEY,
            this
        ) { _, bundle ->
            val apiUrl =
                bundle.getString(SelectInstanceDialog.SELECT_INSTANCE_CURRENT_INSTANCE_API_URL_EXTRA)
            preference.value = apiUrl
            resetForNewInstance()
            childFragmentManager.clearFragmentResultListener(SelectInstanceDialog.SELECT_INSTANCE_RESULT_KEY)
        }
    }

    override fun onResume() {
        super.onResume()
        toggleTvAuthUI()
    }

    private fun toggleTvAuthUI() {
        val connected = TvAuthStore.isConnected()
        findPreference<Preference>(PreferenceKeys.YOUTUBE_TV_CONNECT)?.isVisible = !connected
        findPreference<Preference>(PreferenceKeys.YOUTUBE_TV_IMPORT)?.let { importPref ->
            importPref.isVisible = connected
            importPref.isEnabled = true
            TvAuthStore.getLastImportSummary().takeIf { it.isNotBlank() }?.let { summary ->
                importPref.summary = summary
            }
        }
        findPreference<Preference>(PreferenceKeys.YOUTUBE_TV_DISCONNECT)?.isVisible = connected
    }

    private suspend fun withContextMainToggleTvUi() {
        withContext(Dispatchers.Main) { toggleTvAuthUI() }
    }

    fun toggleAuthAccountActionsUI(hasAuthSupport: Boolean) {
        val loggedIn = PreferenceHelper.getToken().isNotBlank()

        findPreference<Preference>(PreferenceKeys.LOGIN_REGISTER)?.isVisible = !loggedIn && hasAuthSupport
        findPreference<Preference>(PreferenceKeys.LOGOUT)?.isVisible = loggedIn && hasAuthSupport
        findPreference<Preference>(PreferenceKeys.DELETE_ACCOUNT)?.isVisible = loggedIn && hasAuthSupport
    }

    private fun logoutAndUpdateUI(hasAuthSupport: Boolean) {
        if (PreferenceHelper.getToken().isNotBlank()) {
            Toast.makeText(context, getString(R.string.loggedout), Toast.LENGTH_SHORT).show()
            PreferenceHelper.setToken("")
        }
        toggleAuthAccountActionsUI(hasAuthSupport)
    }

    private fun resetForNewInstance() {
        RetrofitInstance.apiLazyMgr.reset()
        ActivityCompat.recreate(requireActivity())
    }

    companion object {
        const val INSTANCE_DIALOG_REQUEST_KEY = "instance_dialog_request_key"

        /** Survives leaving Settings so a slow import pull is not cancelled. */
        private val tvImportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
