package io.github.theioihub.ytuber.helpers

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.workers.NotificationWorker
import java.util.concurrent.TimeUnit

object NotificationHelper {
    private const val NOTIFICATION_WORK_NAME = "NotificationService"
    private const val NOTIFICATION_WORK_NOW_NAME = "NotificationService_now"
    private const val MIN_PERIODIC_MINUTES = 15L

    /**
     * Whether the app is allowed to post notifications.
     * POST_NOTIFICATIONS is only a runtime permission on Android 13+.
     */
    fun hasNotificationPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Enqueue the work manager task
     */
    fun enqueueWork(context: Context, existingPeriodicWorkPolicy: ExistingPeriodicWorkPolicy) {
        // get the notification preferences
        PreferenceHelper.initialize(context)
        val notificationsEnabled = PreferenceHelper.getBoolean(
            PreferenceKeys.NOTIFICATION_ENABLED,
            true
        )

        val workManager = WorkManager.getInstance(context)

        // schedule the work manager request if logged in and notifications enabled
        if (!notificationsEnabled) {
            // cancel the work if notifications are disabled or the user is not logged in
            workManager.cancelUniqueWork(NOTIFICATION_WORK_NAME)
            return
        }

        val checkingFrequency = PreferenceHelper.getString(
            PreferenceKeys.CHECKING_FREQUENCY,
            "60"
        ).toLong()

        // required network type for the work
        val networkType = when (
            PreferenceHelper.getString(PreferenceKeys.REQUIRED_NETWORK, "all")
        ) {
            "all" -> NetworkType.CONNECTED
            "wifi" -> NetworkType.UNMETERED
            "metered" -> NetworkType.METERED
            else -> NetworkType.CONNECTED
        }

        // requirements for the work
        // here: network needed to run the task
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        // WorkManager requires at least 15 minutes for periodic work.
        // For shorter intervals, use a one-time request that reschedules itself.
        if (checkingFrequency < MIN_PERIODIC_MINUTES) {
            val notificationWorker = OneTimeWorkRequestBuilder<NotificationWorker>()
                .setInitialDelay(checkingFrequency, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniqueWork(
                NOTIFICATION_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                notificationWorker
            )
        } else {
            val notificationWorker = PeriodicWorkRequestBuilder<NotificationWorker>(
                checkingFrequency,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            // enqueue the task to the work manager instance
            workManager.enqueueUniquePeriodicWork(
                NOTIFICATION_WORK_NAME,
                existingPeriodicWorkPolicy,
                notificationWorker
            )
        }
    }

    /**
     * Trigger an immediate one-time notification check (manual "Check now").
     */
    fun enqueueNow(context: Context) {
        PreferenceHelper.initialize(context)

        val networkType = when (
            PreferenceHelper.getString(PreferenceKeys.REQUIRED_NETWORK, "all")
        ) {
            "all" -> NetworkType.CONNECTED
            "wifi" -> NetworkType.UNMETERED
            "metered" -> NetworkType.METERED
            else -> NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val request = OneTimeWorkRequestBuilder<NotificationWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            NOTIFICATION_WORK_NOW_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun isSubPeriodicFrequency(frequencyMinutes: Long): Boolean {
        return frequencyMinutes < MIN_PERIODIC_MINUTES
    }
}
