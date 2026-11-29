package com.nexus.music.data.db

import androidx.room.*
import com.nexus.music.playback.decodeSound
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

@Entity(tableName = "sound_schedules", foreignKeys = [
    ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE)
], indices = [Index("playlistId")])
data class SoundSchedule(
    @PrimaryKey val id: String,
    val name: String,
    val playlistId: Long,
    val sound: String,
    val shuffle: Boolean,
    val repeatMode: Int
) {
    internal fun validate() {
        require(name.isNotBlank() && name.length <= 120 && playlistId > 0)
        require(repeatMode in 0..2)
        decodeSound(JSONObject(sound))
    }
}

@Dao
interface SoundScheduleDao {
    @Query("SELECT * FROM sound_schedules ORDER BY name COLLATE NOCASE")
    fun all(): Flow<List<SoundSchedule>>
    @Upsert suspend fun put(row: SoundSchedule)
    @Delete suspend fun delete(row: SoundSchedule)
}
