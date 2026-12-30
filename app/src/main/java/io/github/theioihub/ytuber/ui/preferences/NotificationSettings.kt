package io.github.theioihub.ytuber.ui.preferences

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import androidx.work.ExistingPeriodicWorkPolicy
import io.github.theioihub.ytuber.LibreTubeApp
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.helpers.NotificationHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.ui.base.BasePreferenceFragment

class NotificationSettings : BasePreferenceFragment() {
    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) updateNotificationPrefs()
        updateStatusSummary()
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.notification_settings, rootKey)

        val notificationsEnabled =
            findPreference<SwitchPreferenceCompat>(PreferenceKeys.NOTIFICATION_ENABLED)
        val checkingFrequency = findPreference<ListPreference>(PreferenceKeys.CHECKING_FREQUENCY)
        val requiredNetwork = findPreference<ListPreference>(PreferenceKeys.REQUIRED_NETWORK)

        findPreference<Preference>("notification_status")?.setOnPreferenceClickListener {
            openNotificationSettings()
            true
        }

        findPreference<Preference>("check_notifications_now")?.setOnPreferenceClickListener {
            NotificationHelper.enqueueNow(requireContext())
            it.summary = getString(R.string.checking_new_streams)
            true
        }

        notificationsEnabled?.setOnPreferenceChangeListener { preference, newValue ->
            val wasEnabled = (preference as? SwitchPreferenceCompat)?.isChecked == true
            if (newValue == true) {
                ensureNotificationPermission()
                if (!wasEnabled) {
                    // Start notifications from the moment they are re-enabled instead of
                    // notifying about everything that was uploaded while they were off.
                    PreferenceHelper.resetNotificationBaseline()
                }
            }
            // preference value is persisted after this callback returns
            scheduleNotificationWork()
            true
        }

        checkingFrequency?.setOnPreferenceChangeListener { _, _ ->
            scheduleNotificationWork()
            true
        }

        requiredNetwork?.setOnPreferenceChangeListener { _, _ ->
            scheduleNotificationWork()
            true
        }

        if (notificationsEnabled?.isChecked == true) {
            ensureNotificationPermission()
        }
        updateStatusSummary()
    }

    override fun onResume() {
        super.onResume()
        updateStatusSummary()
        findPreference<Preference>("check_notifications_now")
            ?.setSummary(R.string.check_new_streams_now_summary)
    }

    private fun ensureNotificationPermission() {
        if (!NotificationHelper.hasNotificationPermission(requireContext())) {
            PreferenceHelper.putBoolean(PreferenceKeys.NOTIFICATION_PERMISSION_ASKED, true)
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun updateStatusSummary() {
        val preference = findPreference<Preference>("notification_status") ?: return
        val context = context ?: return

        val permissionGranted = NotificationHelper.hasNotificationPermission(context)
        val channel = NotificationManagerCompat.from(context)
            .getNotificationChannelCompat(LibreTubeApp.PUSH_CHANNEL_NAME)
        val channelEnabled = channel == null || channel.importance != NotificationManagerCompat.IMPORTANCE_NONE

        val permissionText = getString(
            if (permissionGranted) R.string.notification_status_permission_granted
            else R.string.notification_status_permission_missing
        )
        val channelText = getString(
            if (channelEnabled) R.string.notification_status_channel_enabled
            else R.string.notification_status_channel_disabled
        )

        preference.summary = "$permissionText\n$channelText\n${getString(R.string.notification_status_open_settings)}"
    }

    private fun openNotificationSettings() {
        val context = context ?: return
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        runCatching { startActivity(intent) }.onFailure {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                )
            }
        }
    }

    private fun scheduleNotificationWork() {
        // postpone until the new preference value has been persisted
        Handler(Looper.getMainLooper()).post { updateNotificationPrefs() }
    }

    private fun updateNotificationPrefs() {
        val context = context ?: return
        // replace the previous queued work request
        NotificationHelper
            .enqueueWork(
                context = context,
                existingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE
            )
        updateStatusSummary()
    }
}
