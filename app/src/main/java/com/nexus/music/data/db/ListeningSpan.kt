package com.nexus.music.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "listening_spans",
    foreignKeys = [ForeignKey(entity = TrackEntity::class, parentColumns = ["id"],
        childColumns = ["trackId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackId"), Index("epochDay")])
data class ListeningSpan(
    @PrimaryKey val id: String,
    val trackId: Long,
    val epochDay: Long,
    val listenedMs: Long
)

@Dao
abstract class ListeningSpanDao {
    @Query("SELECT * FROM listening_spans WHERE epochDay >= :day")
    abstract fun observeSince(day: Long): Flow<List<ListeningSpan>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(row: ListeningSpan)

    @Query("UPDATE listening_spans SET listenedMs = MAX(listenedMs, :millis) WHERE id = :id AND trackId = :trackId AND epochDay = :day")
    abstract suspend fun advance(id: String, trackId: Long, day: Long, millis: Long)

    @Transaction
    open suspend fun save(row: ListeningSpan) {
        require(row.listenedMs >= 0)
        insert(row)
        advance(row.id, row.trackId, row.epochDay, row.listenedMs)
    }

    @Query("DELETE FROM listening_spans")
    abstract suspend fun clear()
}
