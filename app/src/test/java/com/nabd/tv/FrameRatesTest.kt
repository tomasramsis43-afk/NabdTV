package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameRatesTest {
    private fun pts(fps: Double, n: Int = 48, start: Long = 1_000_000L) = LongArray(n) { start + (it * 1_000_000.0 / fps).toLong() }

    @Test fun snapsToStandardRates() {
        assertEquals(23.976f, FrameRates.snap(23.98f))
        assertEquals(25f, FrameRates.snap(25.1f))
        assertEquals(59.94f, FrameRates.snap(59.9f))
        assertNull(FrameRates.snap(37f))
    }

    @Test fun estimatesFromPresentationTimes() {
        assertEquals(25f, FrameRates.estimate(pts(25.0), 48))
        assertEquals(50f, FrameRates.estimate(pts(50.0), 48))
        assertEquals(23.976f, FrameRates.estimate(pts(24000.0 / 1001), 48))
        assertEquals(29.97f, FrameRates.estimate(pts(30000.0 / 1001), 48))
    }

    @Test fun ignoresASingleJump() {
        val p = pts(25.0)
        for (i in 20 until p.size) p[i] += 400_000L   // a gap (dropped segment) in the middle
        assertEquals(25f, FrameRates.estimate(p, p.size))
    }

    @Test fun tooFewFramesGiveNothing() {
        assertNull(FrameRates.estimate(pts(25.0), 2))
    }

    @Test fun picksTheLowestCleanMultiple() {
        val rates = listOf(60f, 59.94f, 50f, 24f, 23.976f)
        assertEquals(2, FrameRates.pickRate(rates, 25f))          // 50 Hz
        assertEquals(4, FrameRates.pickRate(rates, 23.976f))      // 23.976 Hz, not 24
        assertEquals(1, FrameRates.pickRate(rates, 29.97f))       // 59.94 Hz
        assertEquals(0, FrameRates.pickRate(rates, 30f))          // 60 Hz
        assertNull(FrameRates.pickRate(listOf(60f), 25f))         // a 60 Hz-only panel cannot show 25 fps cleanly
        assertNull(FrameRates.pickRate(rates, 0f))
    }
}
