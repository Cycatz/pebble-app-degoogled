package coredevices.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Fork: one battery level the watch reported, kept on the phone for the Battery screen.
 * [watch] is the watch's serial, [timestamp] epoch milliseconds when the phone saw the level.
 */
@Entity(indices = [Index(value = ["watch", "timestamp"])])
data class BatteryReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val watch: String,
    val level: Int,
    val timestamp: Long,
)

@Dao
interface BatteryReadingDao {
    @Insert
    suspend fun insert(reading: BatteryReadingEntity)

    @Query("SELECT * FROM BatteryReadingEntity WHERE watch = :watch AND timestamp >= :since ORDER BY timestamp ASC")
    fun readingsSince(watch: String, since: Long): Flow<List<BatteryReadingEntity>>

    @Query("SELECT * FROM BatteryReadingEntity WHERE watch = :watch ORDER BY timestamp DESC LIMIT 1")
    suspend fun latest(watch: String): BatteryReadingEntity?

    /** The watch with the most recent reading, for when no watch is connected. */
    @Query("SELECT watch FROM BatteryReadingEntity ORDER BY timestamp DESC LIMIT 1")
    suspend fun latestWatch(): String?

    @Query("DELETE FROM BatteryReadingEntity WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM BatteryReadingEntity")
    suspend fun deleteAll()
}
