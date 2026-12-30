package io.github.theioihub.ytuber.workers

import android.app.Notification
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationManagerCompat.NotificationWithIdAndTag
import androidx.core.app.PendingIntentCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.theioihub.ytuber.LibreTubeApp.Companion.PUSH_CHANNEL_NAME
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.api.SubscriptionHelper
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.extensions.TAG
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.helpers.NotificationHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.repo.FeedRefresh
import io.github.theioihub.ytuber.ui.activities.MainActivity
import io.github.theioihub.ytuber.ui.views.TimePickerPreference
import io.github.theioihub.ytuber.util.DataSaverMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.time.LocalTime

/**
 * The notification worker which checks for new streams in a certain frequency
 */
class NotificationWorker(appContext: Context, parameters: WorkerParameters) :
    CoroutineWorker(appContext, parameters) {
    private val notificationManager = NotificationManagerCompat.from(appContext)

    override suspend fun doWork(): Result {
        val manualCheck = inputData.getBoolean(INPUT_MANUAL_CHECK, false)
        if (!checkTime()) {
            if (!manualCheck) rescheduleIfNeeded()
            return Result.success()
        }
        // check whether there are new streams and notify if there are some
        val result = checkForNewStreams()
        // return success if the API request succeeded
        return if (result) {
            if (!manualCheck) rescheduleIfNeeded()
            Result.success()
        } else {
            Result.retry()
        }
    }

    /**
     * WorkManager enforces a 15-minute minimum for periodic work.
     * For user-selected intervals below that, we schedule the next one-time run manually.
     */
    private fun rescheduleIfNeeded() {
        if (isStopped) return
        val notificationsEnabled = PreferenceHelper.getBoolean(
            PreferenceKeys.NOTIFICATION_ENABLED,
            true
        )
        if (!notificationsEnabled) return

        val checkingFrequency = PreferenceHelper.getString(
            PreferenceKeys.CHECKING_FREQUENCY,
            "60"
        ).toLongOrNull() ?: return

        if (NotificationHelper.isSubPeriodicFrequency(checkingFrequency)) {
            NotificationHelper.scheduleNext(applicationContext)
        }
    }

    /**
     * Determine whether the time is valid to notify
     */
    private fun checkTime(): Boolean {
        if (!PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_TIME_ENABLED, false)) {
            return true
        }

        val start = getTimePickerPref(PreferenceKeys.NOTIFICATION_START_TIME)
        val end = getTimePickerPref(PreferenceKeys.NOTIFICATION_END_TIME)
        val currentTime = LocalTime.now()

        return if (start > end) {
            currentTime !in end..start
        } else {
            currentTime in start..end
        }
    }

    private fun getTimePickerPref(key: String): LocalTime {
        return LocalTime.parse(
            PreferenceHelper.getString(key, TimePickerPreference.DEFAULT_VALUE)
        )
    }

    /**
     * check whether new streams are available in subscriptions
     */
    private suspend fun checkForNewStreams(): Boolean {
        Log.d(TAG(), "Work manager started")

        if (!PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true)) {
            return true
        }

        val enableVideos = PreferenceHelper.getBoolean(PreferenceKeys.VIDEO_NOTIFICATIONS, true)
        val enableShorts = PreferenceHelper.getBoolean(PreferenceKeys.SHORTS_NOTIFICATIONS, true)
        val enableLive = PreferenceHelper.getBoolean(PreferenceKeys.LIVE_NOTIFICATIONS, true)

        // keep the last checked time untouched until notifications can actually be shown,
        // otherwise videos uploaded while permission is missing are silently lost
        if (!NotificationHelper.hasNotificationPermission(applicationContext)) {
            Log.d(TAG(), "Notification permission missing; skipping check")
            return true
        }

        // fetch the users feed
        val videoFeed = try {
            withContext(Dispatchers.IO) {
                SubscriptionHelper.getFeed(FeedRefresh.All)
            }.filter { !it.isUpcoming }
        } catch (_: Exception) {
            return false
        }

        val lastFeedCheckMillis = PreferenceHelper.getLastCheckedFeedTime(seenByUser = false)
        val newestUpload = videoFeed.maxOfOrNull { it.uploaded }?.coerceAtLeast(0L) ?: 0L

        val channelsToIgnore = PreferenceHelper.getIgnorableNotificationChannels()

        val allLiveStreams = videoFeed
            .filter { it.isLive && !it.isUpcoming }
            .distinctBy { it.url?.toID() }
        val currentLiveStreams = allLiveStreams
            .filter { it.uploaderUrl?.toID() !in channelsToIgnore }

        // First time notifications are enabled: store a baseline without spamming.
        val feedBaselineInitialized =
            if (PreferenceHelper.getBoolean(PreferenceKeys.FEED_NOTIFICATION_INITIALIZED, false)) {
                true
            } else if (lastFeedCheckMillis > 0L) {
                // Migrate installs that already stored the legacy feed timestamp.
                PreferenceHelper.putBoolean(PreferenceKeys.FEED_NOTIFICATION_INITIALIZED, true)
                true
            } else {
                false
            }

        if (!feedBaselineInitialized) {
            val baselineTime =
                if (newestUpload > 0L) newestUpload else System.currentTimeMillis()
            PreferenceHelper.updateLastFeedWatchedTime(baselineTime, seenByUser = false)
            PreferenceHelper.recordSeenLiveNotificationIds(allLiveStreams.mapNotNull { it.url?.toID() })
            PreferenceHelper.setLiveNotificationBaselineInitialized(true)
            PreferenceHelper.putBoolean(PreferenceKeys.FEED_NOTIFICATION_INITIALIZED, true)
            return true
        }

        // First run after upgrade (feed baseline exists, but live baseline does not):
        // record currently live IDs silently to avoid spamming old live sessions.
        if (!PreferenceHelper.isLiveNotificationBaselineInitialized()) {
            PreferenceHelper.recordSeenLiveNotificationIds(allLiveStreams.mapNotNull { it.url?.toID() })
            PreferenceHelper.setLiveNotificationBaselineInitialized(true)
        }

        val seenLiveIds = PreferenceHelper.getSeenLiveNotificationIds()
        val newLiveStreams = if (!enableLive) {
            // Remember currently live streams so enabling live notifications later
            // only reports streams that go live after that point.
            val unseenLiveIds = currentLiveStreams.mapNotNull { it.url?.toID() }
                .filter { it !in seenLiveIds }
            if (unseenLiveIds.isNotEmpty()) {
                PreferenceHelper.recordSeenLiveNotificationIds(unseenLiveIds)
            }
            emptyList()
        } else {
            currentLiveStreams.filter { stream ->
                val id = stream.url?.toID()
                !id.isNullOrBlank() && id !in seenLiveIds
            }
        }

        val channelGroups = videoFeed.asSequence()
            // live streams are tracked separately by their IDs
            .filter { !it.isLive }
            // filter the new videos until the last checked video in the feed
            .filter { it.uploaded > lastFeedCheckMillis }
            // respect the per-type notification toggles
            .filter { stream ->
                if (stream.isShort) enableShorts else enableVideos
            }
            // hide for notifications unsubscribed channels
            .filter { it.uploaderUrl?.toID() !in channelsToIgnore }
            // don't notify again for a stream that was already announced while live
            .filter { it.url?.toID() !in seenLiveIds }
            .filter { !it.uploaderUrl.isNullOrBlank() && !it.url.isNullOrBlank() }
            // group the new streams by the uploader
            .groupBy { it.uploaderUrl!!.toID() }

        if (channelGroups.isEmpty() && newLiveStreams.isEmpty()) {
            if (newestUpload > lastFeedCheckMillis) {
                PreferenceHelper.updateLastFeedWatchedTime(newestUpload, seenByUser = false)
            }
            return true
        }

        Log.d(TAG(), "Create notifications for new videos/live streams")

        channelGroups.forEach { (channelId, streams) ->
            createNotificationsForChannel(channelId, streams)
        }

        if (newLiveStreams.isNotEmpty()) {
            newLiveStreams.groupBy { it.uploaderUrl?.toID().orEmpty() }
                .filterKeys { it.isNotBlank() }
                .forEach { (channelId, streams) ->
                    createNotificationsForChannel(channelId, streams)
                }
            PreferenceHelper.recordSeenLiveNotificationIds(newLiveStreams.mapNotNull { it.url?.toID() })
        }

        // update the last feed check time in order to not show the same notification again
        if (newestUpload > lastFeedCheckMillis) {
            PreferenceHelper.updateLastFeedWatchedTime(newestUpload, seenByUser = false)
        }

        // return whether the work succeeded
        return true
    }

    /**
     * Group of notifications created when new streams are found in a given channel.
     *
     * For more information, see https://developer.android.com/develop/ui/views/notifications/group
     */
    private suspend fun createNotificationsForChannel(group: String, streams: List<StreamItem>) {
        val summaryId = group.hashCode()
        val intent = Intent(applicationContext, MainActivity::class.java)
            .setFlags(INTENT_FLAGS)
            .putExtra(IntentData.channelId, group)
        val pendingIntent = PendingIntentCompat
            .getActivity(applicationContext, summaryId, intent, FLAG_UPDATE_CURRENT, false)

        // Create summary notification containing new streams for Android versions below 7.0.
        val newStreams = applicationContext.resources
            .getQuantityString(R.plurals.channel_new_streams, streams.size, streams.size)
        val summary = NotificationCompat.InboxStyle()
            .setSummaryText(newStreams)
        streams.forEach {
            summary.addLine(it.title)
        }
        val summaryNotification = createNotificationBuilder(group)
            .setContentTitle(streams[0].uploaderName)
            .setContentText(newStreams)
            // The intent that will fire when the user taps the notification
            .setContentIntent(pendingIntent)
            .setGroupSummary(true)
            .setStyle(summary)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            // Show channel avatar on Android versions below 7.0.
            .setLargeIcon(downloadImage(streams[0].uploaderAvatar))
            .build()

        // Create stream notifications. These are automatically grouped on Android 7.0 and later.
        val notifications = withContext(Dispatchers.IO) {
            streams.map { async { createStreamNotification(group, it) } }
                .awaitAll()
        }
        notificationManager.notify(notifications)
        notificationManager.notify(summaryId, summaryNotification)
    }

    private suspend fun createStreamNotification(
        group: String,
        stream: StreamItem
    ): NotificationWithIdAndTag {
        val videoId = stream.url!!.toID()
        val intent = Intent(applicationContext, MainActivity::class.java)
            .setFlags(INTENT_FLAGS)
            .putExtra(IntentData.videoId, videoId)
        val notificationId = videoId.hashCode()
        val pendingIntent = PendingIntentCompat
            .getActivity(applicationContext, notificationId, intent, FLAG_UPDATE_CURRENT, false)

        // Load stream thumbnails if the relevant toggle is enabled.
        val thumbnail = downloadImage(stream.thumbnail)

        val notificationBuilder = createNotificationBuilder(group)
            .setContentTitle(stream.title)
            .setContentText(stream.uploaderName)
            // The intent that will fire when the user taps the notification
            .setContentIntent(pendingIntent)
            .setSilent(true)
            .setLargeIcon(thumbnail)
            .setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(thumbnail)
                    .bigLargeIcon(null as Bitmap?) // Hides the icon when expanding
            )

        if (stream.uploaded > 0L) {
            notificationBuilder.setWhen(stream.uploaded).setShowWhen(true)
        } else {
            notificationBuilder.setShowWhen(false)
        }

        return NotificationWithIdAndTag(notificationId, notificationBuilder.build())
    }

    private suspend fun downloadImage(url: String?): Bitmap? {
        // Respect data saver: avoid downloading notification thumbnails when enabled.
        return if (DataSaverMode.isEnabled(applicationContext)) {
            null
        } else {
            ImageHelper.getImage(applicationContext, url)
        }
    }

    private fun createNotificationBuilder(group: String): NotificationCompat.Builder {
        return NotificationCompat.Builder(applicationContext, PUSH_CHANNEL_NAME)
            .setSmallIcon(R.drawable.ic_launcher_lockscreen)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setGroup(group)
            .setCategory(Notification.CATEGORY_SOCIAL)
    }

    companion object {
        const val INPUT_MANUAL_CHECK = "manual_check"

        private const val INTENT_FLAGS = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
}
