package com.nexus.music.playback

import android.os.SystemClock
import android.util.Log
import androidx.room.withTransaction
import com.nexus.music.data.db.ListeningSpan
import com.nexus.music.data.db.NexusDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID

/** Tracks actual elapsed playing time, not track length or seeks. */
internal class ListeningAccumulator(private val newId: () -> String = { UUID.randomUUID().toString() }) {
    private var current: ListeningSpan? = null
    private var lastTick = 0L
    private var lastSaved = 0L

    fun sample(trackId: Long?, day: Long, now: Long, force: Boolean = false): ListeningSpan? {
        val old = current
        var result: ListeningSpan? = null
        if (old != null) {
            val updated = old.copy(listenedMs = old.listenedMs + (now - lastTick).coerceAtLeast(0L))
            val changed = trackId != old.trackId || day != old.epochDay
            if (updated.listenedMs > lastSaved && (changed || force || updated.listenedMs - lastSaved >= 5_000L)) {
                result = updated
                lastSaved = updated.listenedMs
            }
            current = if (changed) null else updated
        }
        if (current == null && trackId != null) {
            current = ListeningSpan(newId(), trackId, day, 0)
            lastSaved = 0L
        }
        lastTick = now
        return result
    }

    fun reset() {
        current = null
        lastSaved = 0
        lastTick = 0
    }
}

/** Called on the service's main thread. The application scope also persists a final
 * sample when the service is destroyed. Writes and history clearing are serialized. */
internal class ListeningRecorder(private val db: NexusDatabase, private val scope: CoroutineScope) {
    private val accumulator = ListeningAccumulator()
    private val lock = Mutex()

    fun sample(trackId: Long?, force: Boolean = false) {
        val row = accumulator.sample(trackId, LocalDate.now().toEpochDay(), SystemClock.elapsedRealtime(), force)
            ?: return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            lock.withLock {
                runCatching { db.listeningSpans().save(row) }
                    .onFailure { Log.w("AuvyxIdentity", "Could not persist listening time", it) }
            }
        }
    }

    suspend fun clearHistory() {
        accumulator.reset()
        lock.withLock {
            db.withTransaction {
                db.historyDao().clear()
                db.listeningSpans().clear()
            }
        }
    }
}
