package io.github.theioihub.ytuber

import android.app.Application
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ExistingPeriodicWorkPolicy
import io.github.theioihub.ytuber.helpers.ImageHelper
import io.github.theioihub.ytuber.helpers.NewPipeExtractorInstance
import io.github.theioihub.ytuber.helpers.NotificationHelper
import io.github.theioihub.ytuber.api.tvauth.TvAuthException
import io.github.theioihub.ytuber.api.tvauth.TvAuthStore
import io.github.theioihub.ytuber.api.tvauth.TvImportRepository
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.helpers.ShortcutHelper
import io.github.theioihub.ytuber.util.ExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LibreTubeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this

        /**
         * Initialize the needed notification channels for DownloadService and BackgroundMode
         */
        initializeNotificationChannels()

        /**
         * Initialize the [PreferenceHelper]
         */
        PreferenceHelper.initialize(applicationContext)
        PreferenceHelper.migrate()

        /**
         * YouTube TV-auth auto-sync: when an account is connected, pull the
         * latest subscriptions/history/playlists in the background at most
         * every [TvAuthStore.AUTO_SYNC_INTERVAL_SEC]. Manual import in
         * Settings always works regardless of the throttle.
         */
        if (TvAuthStore.isSyncDue()) {
            // Stamp the attempt now so failures don't retry on every start.
            TvAuthStore.setLastSyncEpochSec(System.currentTimeMillis() / 1000)
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val result = TvImportRepository.pull()
                    Log.d(
                        TAG,
                        "auto-sync done: channels=${result.channelsImported} " +
                            "history=${result.historyImported} playlists=${result.playlistsImported}"
                    )
                } catch (e: TvAuthException) {
                    Log.w(TAG, "auto-sync failed: ${e.error}")
                } catch (e: Exception) {
                    Log.w(TAG, "auto-sync failed: ${e.message}")
                }
            }
        }

        /**
         * Set the api and the auth api url
         */
        ImageHelper.initializeImageLoader(this)

        /**
         * Initialize the notification listener in the background
         */
        NotificationHelper.enqueueWork(
            context = this,
            existingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.KEEP
        )

        /**
         * Handler for uncaught exceptions
         */
        val defaultExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
        val exceptionHandler = ExceptionHandler(defaultExceptionHandler)
        Thread.setDefaultUncaughtExceptionHandler(exceptionHandler)

        /**
         * Dynamically create App Shortcuts
         */
        ShortcutHelper.createShortcuts(this)

        NewPipeExtractorInstance.init()
    }

    /**
     * Initializes the required notification channels for the app.
     */
    private fun initializeNotificationChannels() {
        val downloadChannel = NotificationChannelCompat.Builder(
            PLAYLIST_DOWNLOAD_ENQUEUE_CHANNEL_NAME,
            NotificationManagerCompat.IMPORTANCE_LOW
        )
            .setName(getString(R.string.download_playlist))
            .setDescription(getString(R.string.enqueue_playlist_description))
            .build()
        val playlistDownloadEnqueueChannel = NotificationChannelCompat.Builder(
            DOWNLOAD_CHANNEL_NAME,
            NotificationManagerCompat.IMPORTANCE_LOW
        )
            .setName(getString(R.string.download_channel_name))
            .setDescription(getString(R.string.download_channel_description))
            .build()
        val playerChannel = NotificationChannelCompat.Builder(
            PLAYER_CHANNEL_NAME,
            NotificationManagerCompat.IMPORTANCE_LOW
        )
            .setName(getString(R.string.player_channel_name))
            .setDescription(getString(R.string.player_channel_description))
            .build()
        val pushChannel = NotificationChannelCompat.Builder(
            PUSH_CHANNEL_NAME,
            NotificationManagerCompat.IMPORTANCE_DEFAULT
        )
            .setName(getString(R.string.push_channel_name))
            .setDescription(getString(R.string.push_channel_description))
            .build()

        val notificationManager = NotificationManagerCompat.from(this)
        notificationManager.createNotificationChannelsCompat(
            listOf(
                downloadChannel,
                playlistDownloadEnqueueChannel,
                pushChannel,
                playerChannel
            )
        )
    }

    companion object {
        private const val TAG = "LibreTubeApp"
        lateinit var instance: LibreTubeApp

        const val DOWNLOAD_CHANNEL_NAME = "download_service"
        const val PLAYLIST_DOWNLOAD_ENQUEUE_CHANNEL_NAME = "playlist_download_enqueue"
        const val PLAYER_CHANNEL_NAME = "player_mode"
        const val PUSH_CHANNEL_NAME = "notification_worker"
    }
}
