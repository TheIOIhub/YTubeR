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
     * Enqueue the work manager task.
     *
     * KEEP is used when the app process starts so that an already scheduled
     * worker (including the currently running one) is not replaced. Any other
     * policy means the interval/network settings changed and the work should
     * be replaced with the updated configuration.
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
            workManager.cancelUniqueWork(NOTIFICATION_WORK_NOW_NAME)
            return
        }

        val checkingFrequency = PreferenceHelper.getString(
            PreferenceKeys.CHECKING_FREQUENCY,
            "60"
        ).toLongOrNull() ?: 60L

        val constraints = buildConstraints()

        val keepExisting = existingPeriodicWorkPolicy == ExistingPeriodicWorkPolicy.KEEP

        // WorkManager requires at least 15 minutes for periodic work.
        // For shorter intervals, use a one-time request that reschedules itself.
        if (checkingFrequency < MIN_PERIODIC_MINUTES) {
            val notificationWorker = OneTimeWorkRequestBuilder<NotificationWorker>()
                .setInitialDelay(checkingFrequency, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniqueWork(
                NOTIFICATION_WORK_NAME,
                if (keepExisting) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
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
                if (keepExisting) ExistingPeriodicWorkPolicy.KEEP
                else ExistingPeriodicWorkPolicy.REPLACE,
                notificationWorker
            )
        }
    }

    /**
     * Enqueue the next one-time run after a sub-15-minute worker has finished.
     * Uses APPEND_OR_REPLACE so the currently running worker is not cancelled.
     */
    fun scheduleNext(context: Context) {
        PreferenceHelper.initialize(context)
        if (!PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true)) return

        val checkingFrequency = PreferenceHelper.getString(
            PreferenceKeys.CHECKING_FREQUENCY,
            "60"
        ).toLongOrNull() ?: return
        if (!isSubPeriodicFrequency(checkingFrequency)) return

        val request = OneTimeWorkRequestBuilder<NotificationWorker>()
            .setInitialDelay(checkingFrequency, TimeUnit.MINUTES)
            .setConstraints(buildConstraints())
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            NOTIFICATION_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    /**
     * Trigger an immediate one-time notification check (manual "Check now").
     */
    fun enqueueNow(context: Context) {
        PreferenceHelper.initialize(context)

        val request = OneTimeWorkRequestBuilder<NotificationWorker>()
            .setConstraints(buildConstraints())
            .setInputData(androidx.work.workDataOf(NotificationWorker.INPUT_MANUAL_CHECK to true))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            NOTIFICATION_WORK_NOW_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun buildConstraints(): Constraints {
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
        return Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
    }

    fun isSubPeriodicFrequency(frequencyMinutes: Long): Boolean {
        return frequencyMinutes < MIN_PERIODIC_MINUTES
    }
}
