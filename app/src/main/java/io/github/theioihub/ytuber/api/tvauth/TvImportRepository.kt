package io.github.theioihub.ytuber.api.tvauth

import android.util.Log
import io.github.theioihub.ytuber.db.DatabaseHolder
import io.github.theioihub.ytuber.db.obj.LocalPlaylist
import io.github.theioihub.ytuber.db.obj.LocalPlaylistItem
import io.github.theioihub.ytuber.db.obj.LocalSubscription
import io.github.theioihub.ytuber.db.obj.WatchHistoryItem

data class TvPullResult(
    val channelsImported: Int,
    val channelsUpdated: Int,
    val historyImported: Int,
    val playlistsImported: Int,
    val playlistVideosImported: Int
)

/**
 * Pure merge plan for subscriptions: returns (toInsert, toUpdate).
 * Existing rows are never deleted; updates only fill changed non-null meta
 * and preserve `verified` (the TV payload carries no verified flag).
 */
fun mergeChannels(
    existing: Map<String, LocalSubscription>,
    imported: List<TvChannel>
): Pair<List<LocalSubscription>, List<LocalSubscription>> {
    val toInsert = mutableListOf<LocalSubscription>()
    val toUpdate = mutableListOf<LocalSubscription>()
    for (channel in imported) {
        val current = existing[channel.channelId]
        if (current == null) {
            toInsert += LocalSubscription(
                channelId = channel.channelId,
                name = channel.name,
                avatar = channel.avatarUrl,
                verified = false
            )
        } else {
            val merged = current.copy(
                name = channel.name ?: current.name,
                avatar = channel.avatarUrl ?: current.avatar
            )
            if (merged != current) toUpdate += merged
        }
    }
    return toInsert to toUpdate
}

/**
 * Manual, read-only pull of the real YouTube subscriptions + watch history
 * into the local Room DB. Additive only; see spikes/android-tv-auth/FINDINGS.md.
 */
object TvImportRepository {
    private const val TAG = "TvImport"

    suspend fun pull(): TvPullResult {
        try {
            if (!TvInnertubeClient.validateAccount()) {
                throw TvAuthException("account_validation_failed")
            }

            val subscriptionsDao = DatabaseHolder.Database.localSubscriptionDao()
            val channels = TvInnertubeClient.fetchAllChannels()
            val existing = subscriptionsDao.getAll().associateBy { it.channelId }
            val (toInsert, toUpdate) = mergeChannels(existing, channels)
            if (toInsert.isNotEmpty()) subscriptionsDao.insertImportedAll(toInsert)
            if (toUpdate.isNotEmpty()) subscriptionsDao.updateAll(toUpdate)

            val history = TvInnertubeClient.fetchHistory()
            Log.d(TAG, "fetched channels=${channels.size} history=${history.size}")
            val items = history.map { entry ->
                WatchHistoryItem(
                    videoId = entry.videoId,
                    title = entry.title,
                    uploader = entry.uploaderName,
                    thumbnailUrl = entry.thumbnailUrl,
                    duration = null,
                    isShort = entry.isShort
                )
            // History is ordered by rowid DESC in the UI; insert oldest first
            // (the API returns newest first) so newest ends up on top.
            }.reversed()
            val insertedRows = if (items.isEmpty()) {
                LongArray(0)
            } else {
                DatabaseHolder.Database.watchHistoryDao().insertImportedAll(items)
            }

            val (playlistsCreated, videosAdded) = importPlaylists()

            TvAuthStore.setLastSyncEpochSec(System.currentTimeMillis() / 1000)
            return TvPullResult(
                channelsImported = toInsert.size,
                channelsUpdated = toUpdate.size,
                historyImported = insertedRows.count { it >= 0 },
                playlistsImported = playlistsCreated,
                playlistVideosImported = videosAdded
            )
        } catch (e: TvAuthException) {
            // A dead refresh token (revoked/expired) must not linger as "connected".
            if (e.error == "invalid_grant") TvAuthStore.clear()
            throw e
        }
    }

    /**
     * Pulls the account playlists exposed by `FEplaylist_aggregation`
     * (on TV these are the special playlists — Liked videos, Watch later —
     * plus any custom playlists the endpoint returns) into local playlists.
     * Matched by exact name; existing videos are kept, missing ones appended
     * in playlist order. Returns (playlistsCreated, videosAdded).
     */
    private suspend fun importPlaylists(): Pair<Int, Int> {
        val playlistsDao = DatabaseHolder.Database.localPlaylistsDao()
        val remotePlaylists = TvInnertubeClient.fetchUserPlaylists()
        Log.d(TAG, "fetched playlists=${remotePlaylists.size}")

        val existingByName = playlistsDao.getAll().associateBy { it.playlist.name }
        var created = 0
        var videosAdded = 0

        for (summary in remotePlaylists) {
            val name = summary.title ?: summary.browseId
            val existing = existingByName[name]
            val playlistId: Int
            var thumbnailUrl = existing?.playlist?.thumbnailUrl.orEmpty()
            if (existing != null) {
                playlistId = existing.playlist.id
            } else {
                val newPlaylist = LocalPlaylist(name = name, thumbnailUrl = "")
                playlistId = playlistsDao.createPlaylist(newPlaylist).toInt()
                created++
            }

            val items = TvInnertubeClient.fetchPlaylistItems(summary.browseId)
            for (entry in items) {
                if (playlistsDao.getPlaylistVideo(playlistId.toString(), entry.videoId) != null) {
                    continue
                }
                playlistsDao.addPlaylistVideo(
                    LocalPlaylistItem(
                        playlistId = playlistId,
                        videoId = entry.videoId,
                        title = entry.title,
                        uploader = entry.uploaderName,
                        thumbnailUrl = entry.thumbnailUrl,
                        duration = null
                    )
                )
                videosAdded++
                if (thumbnailUrl.isEmpty()) {
                    entry.thumbnailUrl?.let { thumb ->
                        thumbnailUrl = thumb
                        playlistsDao.updatePlaylist(
                            LocalPlaylist(id = playlistId, name = name, thumbnailUrl = thumb)
                        )
                    }
                }
            }
        }
        return created to videosAdded
    }
}
