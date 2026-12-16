package io.github.theioihub.ytuber.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.theioihub.ytuber.db.obj.LocalSubscription

@Dao
interface LocalSubscriptionDao {
    @Query("SELECT * FROM localSubscription")
    suspend fun getAll(): List<LocalSubscription>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(localSubscription: LocalSubscription)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(localSubscriptions: List<LocalSubscription>)

    /** Insert-only variant for TV-auth imports: never overwrites existing rows. Returns row ids, -1 when ignored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedAll(localSubscriptions: List<LocalSubscription>): LongArray

    @Update
    suspend fun updateAll(localSubscriptions: List<LocalSubscription>)

    @Query("DELETE FROM localSubscription WHERE channelId = :channelId")
    suspend fun deleteById(channelId: String)

    /**
     * Get all channels that DO NOT contain any meta info (such as their name) yet.
     */
    @Query("SELECT * FROM localSubscription WHERE name IS NULL")
    suspend fun getChannelsWithoutMetaInfo(): List<LocalSubscription>

    @Query("SELECT EXISTS(SELECT * FROM localSubscription WHERE channelId = :channelId)")
    suspend fun includes(channelId: String): Boolean
}
