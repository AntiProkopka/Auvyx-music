package com.nexus.music.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "sound_versions", foreignKeys = [
    ForeignKey(TrackEntity::class, ["id"], ["rootId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(TrackEntity::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)
], indices = [Index("rootId"), Index("trackId")])
data class SoundVersion(
    @PrimaryKey val id: String,
    val rootId: Long,
    val trackId: Long,
    val label: String,
    val speed: Float? = null,
    val pitch: Float? = null
) {
    internal fun validate() {
        require(label.isNotBlank() && label.length <= 120)
        require((speed == null) == (pitch == null))
        require(speed == null || speed.isFinite() && speed in .5f..2f)
        require(pitch == null || pitch.isFinite() && pitch in .5f..2f)
        require(speed != null || rootId != trackId)
    }
}

@Dao
abstract class SoundVersionDao {
    @Query("SELECT * FROM sound_versions ORDER BY rootId, label COLLATE NOCASE, id")
    abstract fun all(): Flow<List<SoundVersion>>

    @Query("SELECT * FROM sound_versions")
    abstract suspend fun snapshot(): List<SoundVersion>

    @Upsert
    abstract suspend fun put(row: SoundVersion)

    @Delete
    abstract suspend fun delete(row: SoundVersion)

    @Transaction
    open suspend fun save(row: SoundVersion) {
        row.validate()
        val rows = snapshot().filter { it.id != row.id }
        require(versionRoot(rows, row.rootId) == row.rootId) { "Выберите основную композицию" }
        require(versionRoot(rows, row.trackId).let { it == row.trackId || it == row.rootId }) {
            "Композиция уже входит в другую группу"
        }
        require(rows.none { it.rootId == row.trackId && it.rootId != row.rootId }) {
            "У композиции уже есть собственная группа"
        }
        if (row.speed == null) require(rows.none {
            it.rootId == row.rootId && it.trackId == row.trackId && it.speed == null
        }) { "Версия уже добавлена" }
        put(row)
    }
}

internal fun versionRoot(rows: List<SoundVersion>, trackId: Long): Long =
    rows.firstOrNull { it.trackId == trackId }?.rootId ?: trackId

internal fun versionGroup(rows: List<SoundVersion>, trackId: Long): List<SoundVersion> {
    val root = versionRoot(rows, trackId)
    return rows.filter { it.rootId == root }
}
