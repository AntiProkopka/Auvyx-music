package com.nexus.music.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A confirmed correspondence between a Spotify recording and the YouTube Music video used for
 * its audio.
 *
 * Only stable identifiers are stored. The signed audio URL is never persisted: it is resolved
 * again on every playback, so an expired signature can never be replayed from the database.
 */
@Entity(tableName = "spotify_links")
data class SpotifyLink(
    @PrimaryKey val spotifyId: String,
    val youtubeVideoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUri: String?,
    val confirmedAt: Long,
    /** True when the user picked this match by hand, so an automatic run must not overwrite it. */
    val manual: Boolean = false
)

@Dao
interface SpotifyLinkDao {
    @Query("SELECT * FROM spotify_links WHERE spotifyId = :spotifyId")
    suspend fun get(spotifyId: String): SpotifyLink?

    @Query("SELECT * FROM spotify_links ORDER BY confirmedAt DESC")
    fun observeAll(): Flow<List<SpotifyLink>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(link: SpotifyLink)

    @Query("DELETE FROM spotify_links WHERE spotifyId = :spotifyId")
    suspend fun remove(spotifyId: String)
}
