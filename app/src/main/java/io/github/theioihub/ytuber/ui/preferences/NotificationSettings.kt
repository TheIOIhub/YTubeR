package io.github.theioihub.ytuber.ui.preferences

import android.Manifest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.ListPreference
import androidx.preference.SwitchPreferenceCompat
import androidx.work.ExistingPeriodicWorkPolicy
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.helpers.NotificationHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.ui.base.BasePreferenceFragment

class NotificationSettings : BasePreferenceFragment() {
    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        updateNotificationPrefs()
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.notification_settings, rootKey)

        val notificationsEnabled =
            findPreference<SwitchPreferenceCompat>(PreferenceKeys.NOTIFICATION_ENABLED)
        val checkingFrequency = findPreference<ListPreference>(PreferenceKeys.CHECKING_FREQUENCY)
        val requiredNetwork = findPreference<ListPreference>(PreferenceKeys.REQUIRED_NETWORK)

        notificationsEnabled?.setOnPreferenceChangeListener { _, newValue ->
            if (newValue == true &&
                !NotificationHelper.hasNotificationPermission(requireContext())
            ) {
                PreferenceHelper.putBoolean(
                    PreferenceKeys.NOTIFICATION_PERMISSION_ASKED,
                    true
                )
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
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

        if (PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true) &&
            !NotificationHelper.hasNotificationPermission(requireContext())
        ) {
            PreferenceHelper.putBoolean(PreferenceKeys.NOTIFICATION_PERMISSION_ASKED, true)
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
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
    }
}
