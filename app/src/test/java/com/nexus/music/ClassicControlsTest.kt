package com.nexus.music

import com.nexus.music.ui.components.classicFraction
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassicControlsTest {
    @Test fun fractionClampsOutsideRange() {
        assertEquals(0f, classicFraction(-1f, 0f..1f), .0001f)
        assertEquals(1f, classicFraction(2f, 0f..1f), .0001f)
    }

    @Test fun equalizerNeutralIsExactlyHalf() {
        assertEquals(.5f, classicFraction(0f, -12f..12f), .0001f)
        assertEquals(.75f, classicFraction(6f, -12f..12f), .0001f)
    }

    @Test fun invalidRangeDoesNotDrawAnInvalidTrack() {
        assertEquals(0f, classicFraction(1f, 0f..0f), .0001f)
        assertEquals(0f, classicFraction(Float.NaN, 0f..1f), .0001f)
    }
}
