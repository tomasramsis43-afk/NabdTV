package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class NightCompressorTest {
    private val rate = 48_000

    /** Stereo sine at [amp] (0..1), one second. */
    private fun sine(amp: Float, seconds: Float = 1f): ShortArray {
        val frames = (rate * seconds).toInt()
        val out = ShortArray(frames * 2)
        for (f in 0 until frames) {
            val v = (sin(2 * PI * 440 * f / rate) * amp * 32767).toInt().toShort()
            out[2 * f] = v; out[2 * f + 1] = v
        }
        return out
    }

    /** RMS of the last half (after the envelope has settled), 0..1. */
    private fun rms(buf: ShortArray): Double {
        val from = buf.size / 2
        var sum = 0.0
        for (i in from until buf.size) { val v = buf[i] / 32768.0; sum += v * v }
        return sqrt(sum / (buf.size - from))
    }

    private fun processed(amp: Float): ShortArray = sine(amp).also { NightCompressor(rate, 2).process(it, it.size / 2) }

    @Test fun loudGetsQuieterAndQuietGetsLouder() {
        val loud = processed(0.9f)
        val quiet = processed(0.03f)
        assertTrue("loud input is turned down", rms(loud) < rms(sine(0.9f)))
        assertTrue("quiet input is turned up", rms(quiet) > rms(sine(0.03f)) * 1.5)
    }

    @Test fun narrowsTheGapBetweenLoudAndQuiet() {
        val before = rms(sine(0.9f)) / rms(sine(0.03f))
        val after = rms(processed(0.9f)) / rms(processed(0.03f))
        assertTrue("dynamic range shrinks ($before → $after)", after < before / 3)
    }

    @Test fun silenceStaysSilent() {
        val buf = ShortArray(9600)
        NightCompressor(rate, 2).process(buf, buf.size / 2)
        assertTrue(buf.all { it.toInt() == 0 })
    }

    @Test fun noiseFloorIsNotLifted() {
        val noise = sine(0.0005f)   // about -66 dBFS, under the gate
        val ref = rms(noise)
        NightCompressor(rate, 2).process(noise, noise.size / 2)
        assertEquals(ref, rms(noise), ref * 0.1)
    }

    @Test fun neverClipsHard() {
        val buf = ShortArray(4800) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        NightCompressor(rate, 2, makeupDb = 20f).process(buf, buf.size / 2)
        assertTrue(buf.all { abs(it.toInt()) < 32767 })
    }

    @Test fun softLimitIsIdentityBelowKneeAndBounded() {
        assertEquals(0.5f, NightCompressor.softLimit(0.5f), 0f)
        assertEquals(-0.5f, NightCompressor.softLimit(-0.5f), 0f)
        assertTrue(NightCompressor.softLimit(3f) < 1f)
        assertTrue(NightCompressor.softLimit(-3f) > -1f)
    }

    @Test fun channelsShareOneGain() {
        // Left loud, right silent: the right channel must stay silent (no gain pumping into it) and the left is compressed.
        val frames = rate / 2
        val buf = ShortArray(frames * 2)
        for (f in 0 until frames) buf[2 * f] = (sin(2 * PI * 440 * f / rate) * 0.9 * 32767).toInt().toShort()
        NightCompressor(rate, 2).process(buf, frames)
        assertTrue((0 until frames).all { buf[2 * it + 1].toInt() == 0 })
    }
}
