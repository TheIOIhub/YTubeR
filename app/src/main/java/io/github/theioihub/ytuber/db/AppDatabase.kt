package io.github.theioihub.ytuber.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import io.github.theioihub.ytuber.db.dao.CustomInstanceDao
import io.github.theioihub.ytuber.db.dao.DownloadDao
import io.github.theioihub.ytuber.db.dao.LocalPlaylistsDao
import io.github.theioihub.ytuber.db.dao.LocalSubscriptionDao
import io.github.theioihub.ytuber.db.dao.PlaylistBookmarkDao
import io.github.theioihub.ytuber.db.dao.SearchHistoryDao
import io.github.theioihub.ytuber.db.dao.SubscriptionGroupsDao
import io.github.theioihub.ytuber.db.dao.SubscriptionsFeedDao
import io.github.theioihub.ytuber.db.dao.WatchHistoryDao
import io.github.theioihub.ytuber.db.dao.WatchPositionDao
import io.github.theioihub.ytuber.db.obj.CustomInstance
import io.github.theioihub.ytuber.db.obj.Download
import io.github.theioihub.ytuber.db.obj.DownloadChapter
import io.github.theioihub.ytuber.db.obj.DownloadItem
import io.github.theioihub.ytuber.db.obj.DownloadPlaylist
import io.github.theioihub.ytuber.db.obj.DownloadPlaylistVideosCrossRef
import io.github.theioihub.ytuber.db.obj.DownloadSponsorBlockSegment
import io.github.theioihub.ytuber.db.obj.LocalPlaylist
import io.github.theioihub.ytuber.db.obj.LocalPlaylistItem
import io.github.theioihub.ytuber.db.obj.LocalSubscription
import io.github.theioihub.ytuber.db.obj.PlaylistBookmark
import io.github.theioihub.ytuber.db.obj.SearchHistoryItem
import io.github.theioihub.ytuber.db.obj.SubscriptionGroup
import io.github.theioihub.ytuber.db.obj.SubscriptionsFeedItem
import io.github.theioihub.ytuber.db.obj.WatchHistoryItem
import io.github.theioihub.ytuber.db.obj.WatchPosition

@Database(
    entities = [
        WatchHistoryItem::class,
        WatchPosition::class,
        SearchHistoryItem::class,
        CustomInstance::class,
        LocalSubscription::class,
        PlaylistBookmark::class,
        LocalPlaylist::class,
        LocalPlaylistItem::class,
        Download::class,
        DownloadItem::class,
        DownloadChapter::class,
        DownloadSponsorBlockSegment::class,
        DownloadPlaylist::class,
        DownloadPlaylistVideosCrossRef::class,
        SubscriptionGroup::class,
        SubscriptionsFeedItem::class
    ],
    version = 25,
    autoMigrations = [
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 23, to = 24, spec = DatabaseHolder.MIGRATION_23_24::class),
        AutoMigration(from = 24, to = 25),
    ]
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    /**
     * Watch History
     */
    abstract fun watchHistoryDao(): WatchHistoryDao

    /**
     * Watch Positions
     */
    abstract fun watchPositionDao(): WatchPositionDao

    /**
     * Search History
     */
    abstract fun searchHistoryDao(): SearchHistoryDao

    /**
     * Custom Instances
     */
    abstract fun customInstanceDao(): CustomInstanceDao

    /**
     * Local Subscriptions
     */
    abstract fun localSubscriptionDao(): LocalSubscriptionDao

    /**
     * Bookmarked Playlists
     */
    abstract fun playlistBookmarkDao(): PlaylistBookmarkDao

    /**
     * Local playlists
     */
    abstract fun localPlaylistsDao(): LocalPlaylistsDao

    /**
     * Downloads
     */
    abstract fun downloadDao(): DownloadDao

    /**
     * Subscription groups
     */
    abstract fun subscriptionGroupsDao(): SubscriptionGroupsDao

    /**
     * Locally cached subscription feed
     */
    abstract fun feedDao(): SubscriptionsFeedDao
}
