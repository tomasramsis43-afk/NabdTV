package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class RebufferLadderTest {
    /** One cut: the player calls the check many times while it waits, then plays again. */
    private fun cut(l: RebufferLadder, at: Long, checks: Int = 20): Long {
        var need = 0L
        repeat(checks) { need = l.requiredMs(at + it * 10L, rebuffering = true) }
        return need
    }

    @Test fun firstCutUsesTheProfileWait() {
        assertEquals(3_000L, cut(RebufferLadder(3_000L, 12_000L), 10_000L))
    }

    @Test fun eachRecentCutWaitsLonger() {
        val l = RebufferLadder(3_000L, 12_000L)
        assertEquals(3_000L, cut(l, 10_000L))
        assertEquals(6_000L, cut(l, 30_000L))
        assertEquals(9_000L, cut(l, 50_000L))
        assertEquals(12_000L, cut(l, 70_000L))
        assertEquals(12_000L, cut(l, 90_000L))   // capped
    }

    @Test fun manyChecksInOneCutCountOnce() {
        val l = RebufferLadder(3_000L, 12_000L)
        assertEquals(3_000L, cut(l, 10_000L, checks = 500))
    }

    @Test fun oldCutsLeaveTheWindow() {
        val l = RebufferLadder(3_000L, 12_000L)
        cut(l, 0L); cut(l, 20_000L); cut(l, 40_000L)
        val later = 40_000L + RebufferLadder.WINDOW_MS + 1_000L
        assertEquals(3_000L, cut(l, later))
    }

    @Test fun startingAChannelIsNotACut() {
        val l = RebufferLadder(3_000L, 12_000L)
        repeat(50) { l.requiredMs(1_000L + it * 10L, rebuffering = false) }   // zapping / first start
        assertEquals(0, l.recentCuts)
        assertEquals(3_000L, cut(l, 5_000L))
    }

    @Test fun capBelowBaseKeepsBase() {
        assertEquals(5_000L, cut(RebufferLadder(5_000L, 2_000L), 0L))
    }
}
