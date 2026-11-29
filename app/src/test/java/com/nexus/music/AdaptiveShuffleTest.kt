package com.nexus.music

import com.nexus.music.playback.*
import org.junit.Assert.*
import org.junit.Test

class AdaptiveShuffleTest {
    @Test fun orderKeepsEveryOccurrenceAndStartsAtCurrentTrack() {
        val rows = listOf(ShuffleCandidate(0,"A",9,0), ShuffleCandidate(1,"A",1,0),
            ShuffleCandidate(2,"B",0,0), ShuffleCandidate(3,"B",4,0))
        val order = adaptiveOrder(rows, 1, ShufflePreferences(adaptive = true), 1_000_000L, 123)
        assertEquals(1, order.first())
        assertEquals(setOf(0,1,2,3), order.toSet())
        assertEquals(4, order.size)
        assertEquals("B", rows[order[1]].artist)
    }

    @Test fun rarePriorityAndRecentDeferralDoNotDeleteTracks() {
        val rows = listOf(ShuffleCandidate(0,"A",5,0), ShuffleCandidate(1,"B",0,999_999L),
            ShuffleCandidate(2,"C",2,0), ShuffleCandidate(3,"D",0,0))
        val options = ShufflePreferences(true, ShuffleBias.Rare, false, true)
        val order = adaptiveOrder(rows, 0, options, 1_000_000L, 5)
        assertArrayEquals(intArrayOf(0,3,2,1), order)
        assertEquals(options, ShufflePreferences.decode(options.encode()))
    }
}
