package com.nexus.music

import android.app.Application
import android.net.Uri
import androidx.room.Room
import com.nexus.music.data.backup.LibraryExport
import com.nexus.music.data.backup.LibraryImport
import com.nexus.music.data.db.*
import com.nexus.music.data.settings.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ProviderLibraryRegressionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun db() = Room.inMemoryDatabaseBuilder(context, NexusDatabase::class.java)
        .allowMainThreadQueries().build()

    private fun entry(source: String, key: String, scheme: String) = TrackEntity(
        uri = "$scheme://track/$key",
        title = "Fixture", artist = "Fixture artist", album = "",
        durationMs = 180000L, addedAt = 1L, source = source,
        sourceId = key, isFavorite = true
    )

    @Test fun providerTracksRemainDistinctAndBackupPreservesRelations() = runBlocking {
        val source = db()
        val destination = db()
        val file = File.createTempFile("provider-library", ".json", context.cacheDir)
        try {
            val rows = listOf(
                entry("yandex", "42", "auvyx-yandex"),
                entry("vk", "-1_42", "auvyx-vk"),
                entry("youtube", "example1234", "auvyx-yt"),
                entry("soundcloud", "42", "auvyx-sc")
            )
            val ids = rows.map { source.trackDao().insertOrIgnore(it) }
            assertEquals(4, ids.distinct().size)
            val playlist = source.playlistDao().insertPlaylist(PlaylistEntity(name = "Mixed", createdAt = 1))
            ids.forEachIndexed { index, id ->
                source.playlistDao().insertLink(PlaylistTrackEntity(playlistId = playlist, trackId = id, position = index))
                source.historyDao().insert(HistoryEntity(trackId = id, playedAt = index.toLong()))
            }
            source.queueDao().replace(ids.mapIndexed { index, id -> QueueEntity(index, id) })
            assertEquals(1, source.playlistDao().observePlaylistsForSources(listOf("soundcloud")).first().single().trackCount)
            assertEquals(4, source.playlistDao().observePlaylistsForSources(rows.map { it.source }).first().single().trackCount)
            val settings = SettingsStore(context)
            val uri = Uri.fromFile(file)
            LibraryExport.write(context.contentResolver, uri, source, settings)
            repeat(2) { LibraryImport.read(context.contentResolver, uri, destination, settings) }
            val restored = destination.playlistDao().observePlaylistsForSources(rows.map { it.source }).first().single()
            assertEquals(4, restored.trackCount)
            val tracks = destination.playlistDao().observeTracks(restored.id).first()
            assertEquals(rows.map { it.source to it.sourceId }, tracks.map { it.source to it.sourceId })
            assertEquals(4, destination.trackDao().observeFavorites().first().size)
            assertEquals(4, destination.historyDao().observeRecent(10).first().size)
            assertEquals(tracks.map { it.id }, destination.queueDao().getAll().map { it.trackId })

            val bad = JSONObject(file.readText())
            val data = bad.getJSONObject("tables").getJSONArray("tracks")
            for (i in 0 until data.length()) {
                val row = data.getJSONObject(i)
                if (row.getString("source") == "yandex") row.put("uri", "https://example.com/temporary.mp3")
            }
            file.writeText(bad.toString())
            assertTrue(runCatching { LibraryImport.read(context.contentResolver, uri, destination, settings) }.isFailure)
            assertEquals(4, destination.trackDao().getAll().size)
        } finally {
            source.close()
            destination.close()
            file.delete()
        }
        Unit
    }
}
