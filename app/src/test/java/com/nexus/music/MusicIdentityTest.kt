package com.nexus.music

import com.nexus.music.data.db.HistoryEntity
import com.nexus.music.data.db.ListeningSpan
import com.nexus.music.data.db.identityStats
import com.nexus.music.playback.ListeningAccumulator
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset

class MusicIdentityTest {
    @Test fun historicalStartsDoNotInventListeningTime() {
        val result = identityStats(setOf(1), listOf(HistoryEntity(1, 1, 1000)), emptyList(), emptySet(), ZoneOffset.UTC)
        assertEquals(1L, result.starts)
        assertNull(result.listenedMs)
    }

    @Test fun identityFiltersOtherTracks() {
        val result = identityStats(setOf(1),
            listOf(HistoryEntity(1, 1, 1000), HistoryEntity(2, 2, 1000)),
            listOf(ListeningSpan("a", 1, 0, 1500), ListeningSpan("b", 2, 0, 9000)),
            setOf(2), ZoneOffset.UTC)
        assertEquals(1L, result.starts)
        assertEquals(1500L, result.listenedMs)
        assertFalse(result.hasSoundProfile)
    }

    @Test fun playbackTimeExcludesPauseAndFlushesAtTrackChange() {
        var next = 0
        val acc = ListeningAccumulator { (++next).toString() }
        assertNull(acc.sample(1, 0, 1000))
        assertEquals(5000L, acc.sample(1, 0, 6000)?.listenedMs)
        assertEquals(5500L, acc.sample(null, 0, 6500)?.listenedMs)
        assertNull(acc.sample(1, 0, 12000))
        val row = acc.sample(2, 0, 14000)
        assertEquals(2000L, row?.listenedMs)
        assertEquals(1L, row?.trackId)
    }
}
