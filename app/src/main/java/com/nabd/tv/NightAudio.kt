@file:kotlin.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tanh

/** Night mode switch, read by every player's audio processor (changes apply at the next audio buffer). */
object NightAudioBus {
    @Volatile var on: Boolean = false
}

/**
 * Night mode: a gentle compressor that brings loud scenes down and quiet dialogue up, so the volume stays even
 * between scenes, adverts and channels. Works on interleaved 16-bit PCM; the channels share one envelope so the
 * stereo image does not move. Pure Kotlin (no Android types) so it can be unit tested on the JVM.
 *
 * - envelope: peak follower, fast attack / slow release
 * - above [thresholdDb] the level rises only 1/[ratio] as fast
 * - [makeupDb] lifts everything back up (quiet speech ends up louder)
 * - near-silence (below [gateDb]) is not lifted, so hiss and background noise stay where they were
 * - a soft limiter keeps every sample inside the 16-bit range (no hard clipping)
 */
class NightCompressor(
    sampleRate: Int,
    private val channels: Int,
    private val thresholdDb: Float = -30f,
    private val ratio: Float = 4f,
    private val makeupDb: Float = 9f,
    private val gateDb: Float = -60f,
    attackMs: Float = 4f,
    releaseMs: Float = 300f
) {
    private val attack = coef(sampleRate, attackMs)
    private val release = coef(sampleRate, releaseMs)
    private var env = 0f

    /** Processes [frames] interleaved frames of [buf] in place. */
    fun process(buf: ShortArray, frames: Int) {
        val ch = channels.coerceAtLeast(1)
        var i = 0
        for (f in 0 until frames) {
            var peak = 0f
            for (c in 0 until ch) {
                val v = abs(buf[i + c].toFloat()) / 32768f
                if (v > peak) peak = v
            }
            env = if (peak > env) attack * env + (1 - attack) * peak else release * env + (1 - release) * peak
            val g = gainFor(env)
            for (c in 0 until ch) {
                buf[i + c] = toShort(softLimit(buf[i + c] / 32768f * g))
            }
            i += ch
        }
    }

    /** Linear gain for an envelope level (0..1). */
    internal fun gainFor(level: Float): Float {
        val db = 20f * log10(level.coerceAtLeast(1e-6f))
        val over = db - thresholdDb
        val reduction = if (over > 0f) over * (1f - 1f / ratio) else 0f
        // Fade the make-up gain in between the gate and 10 dB above it: silence and noise are not amplified.
        val makeup = makeupDb * ((db - gateDb) / 10f).coerceIn(0f, 1f)
        return 10f.pow((makeup - reduction) / 20f)
    }

    companion object {
        private const val KNEE = 0.89f
        private const val CEIL = 0.98f

        private fun coef(rate: Int, ms: Float): Float = exp(-1.0 / (rate.coerceAtLeast(1) * ms / 1000.0)).toFloat()

        /** Identity below [KNEE]; above it the curve bends smoothly toward [CEIL] (just under full scale) and never passes it. */
        internal fun softLimit(x: Float): Float {
            val a = abs(x)
            if (a <= KNEE) return x
            val y = KNEE + (CEIL - KNEE) * tanh((a - KNEE) / (CEIL - KNEE))
            return if (x < 0) -y else y
        }

        private fun toShort(x: Float): Short = (x * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }
}

/** Media3 wrapper around [NightCompressor]; passes audio through untouched while night mode is off. */
@UnstableApi
class NightAudioProcessor : BaseAudioProcessor() {
    private var comp: NightCompressor? = null
    private var fmt = AudioProcessor.AudioFormat.NOT_SET
    private var scratch = ShortArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // Only 16-bit PCM is handled; anything else makes this processor inactive (audio passes untouched).
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        fmt = inputAudioFormat
        comp = NightCompressor(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val out = replaceOutputBuffer(bytes)
        val c = comp
        if (!NightAudioBus.on || c == null) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val samples = bytes / 2
        if (scratch.size < samples) scratch = ShortArray(samples)
        inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().get(scratch, 0, samples)
        inputBuffer.position(inputBuffer.position() + samples * 2)
        if (inputBuffer.hasRemaining()) inputBuffer.position(inputBuffer.limit())   // odd trailing byte (never expected)
        c.process(scratch, samples / fmt.channelCount.coerceAtLeast(1))
        out.asShortBuffer().put(scratch, 0, samples)
        out.position(samples * 2)
        out.flip()
    }

    override fun onReset() {
        comp = null
        fmt = AudioProcessor.AudioFormat.NOT_SET
    }
}
