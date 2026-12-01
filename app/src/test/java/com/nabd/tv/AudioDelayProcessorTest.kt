package com.nabd.tv

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioDelayProcessorTest {
    private fun processor(offsetMs: Int): AudioDelayProcessor {
        AudioDelayBus.ms = offsetMs
        return AudioDelayProcessor().apply {
            configure(AudioProcessor.AudioFormat(1_000, 2, C.ENCODING_PCM_16BIT))
            flush()
        }
    }

    private fun outputBytes(processor: AudioDelayProcessor): ByteArray {
        val output = processor.output
        return ByteArray(output.remaining()).also { output.get(it) }
    }

    @Test fun positiveOffsetInsertsSilenceAtStreamStart() {
        try {
            val processor = processor(2)
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4)))
            assertArrayEquals(
                byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 2, 3, 4),
                outputBytes(processor)
            )
        } finally {
            AudioDelayBus.ms = 0
        }
    }

    @Test fun largePositiveOffsetWritesSilenceAcrossMultipleChunks() {
        try {
            AudioDelayBus.ms = 2_000
            val processor = AudioDelayProcessor().apply {
                configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
                flush()
            }
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(9, 8, 7, 6)))
            val output = processor.output
            assertEquals(384_004, output.remaining())
            repeat(384_000) { assertEquals(0, output.get(it).toInt()) }
            assertArrayEquals(byteArrayOf(9, 8, 7, 6), ByteArray(4).also { output.position(384_000); output.get(it) })
        } finally {
            AudioDelayBus.ms = 0
        }
    }

    @Test fun negativeOffsetDropsFramesAcrossMultipleBuffers() {
        try {
            val processor = processor(-2)
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4)))
            assertEquals(0, outputBytes(processor).size)

            processor.queueInput(ByteBuffer.wrap(byteArrayOf(5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)))
            assertArrayEquals(byteArrayOf(9, 10, 11, 12, 13, 14, 15, 16), outputBytes(processor))
        } finally {
            AudioDelayBus.ms = 0
        }
    }

    @Test fun switchingFromNegativeToPositiveOffsetCancelsPendingDrop() {
        try {
            val processor = processor(-2)
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4)))
            assertEquals(0, outputBytes(processor).size)

            AudioDelayBus.ms = 1
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(5, 6, 7, 8)))
            assertArrayEquals(
                byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 5, 6, 7, 8),
                outputBytes(processor)
            )
        } finally {
            AudioDelayBus.ms = 0
        }
    }

    @Test fun offsetIsReappliedAfterFlush() {
        try {
            val processor = processor(1)
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4)))
            assertEquals(8, outputBytes(processor).size)

            processor.flush()
            processor.queueInput(ByteBuffer.wrap(byteArrayOf(5, 6, 7, 8)))
            assertEquals(8, outputBytes(processor).size)
        } finally {
            AudioDelayBus.ms = 0
        }
    }
}
