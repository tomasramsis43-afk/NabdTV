package com.nabd.tv

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LimitedInputStreamTest {
    @Test fun acceptsStreamExactlyAtLimit() {
        val input = LimitedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3)
        val actual = ByteArray(3)
        assertEquals(3, input.read(actual))
        assertEquals(-1, input.read())
        assertArrayEquals(byteArrayOf(1, 2, 3), actual)
    }

    @Test fun rejectsBytesBeyondLimit() {
        val input = LimitedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), 3)
        val actual = ByteArray(3)
        assertEquals(3, input.read(actual))
        try {
            input.read()
            throw AssertionError("Expected oversized stream to be rejected")
        } catch (_: IOException) {
            // Expected: no byte beyond the configured limit is accepted.
        }
    }
}
