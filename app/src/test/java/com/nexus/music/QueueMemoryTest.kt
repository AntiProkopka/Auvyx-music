package com.nexus.music

import com.nexus.music.playback.QueueSnapshot
import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class QueueMemoryTest {
    @Test fun snapshotRoundTripKeepsDuplicatesAndPosition() {
        val original = QueueSnapshot(listOf(1, 2, 1, 3), 2, 1400, true, Player.REPEAT_MODE_ALL, true)
        assertEquals(original, QueueSnapshot.decode(original.encode()))
        val restored = original.available(setOf(1L, 3L))!!
        assertEquals(listOf(1L, 1L, 3L), restored.ids)
        assertEquals(1, restored.index)
        assertEquals(1400L, restored.positionMs)
    }

    @Test fun deletedCurrentTrackRestoresNextWithoutWrongPosition() {
        val original = QueueSnapshot(listOf(1, 2, 3), 1, 1400, false, Player.REPEAT_MODE_OFF, false)
        val restored = original.available(setOf(1L, 3L))!!
        assertEquals(1, restored.index)
        assertEquals(0L, restored.positionMs)
        assertNull(original.available(emptySet()))
        assertNull(QueueSnapshot.decode("invalid"))
    }
}
