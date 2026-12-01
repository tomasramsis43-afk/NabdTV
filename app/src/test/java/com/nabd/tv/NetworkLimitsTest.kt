package com.nabd.tv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkLimitsTest {
    @Test fun copiesStreamWithinLimit() {
        val bytes = "bounded response".toByteArray()
        val output = ByteArrayOutputStream()
        val copied = ByteArrayInputStream(bytes).copyToLimited(output, bytes.size.toLong())
        assertEquals(bytes.size.toLong(), copied)
        assertArrayEquals(bytes, output.toByteArray())
    }

    @Test fun rejectsStreamLargerThanLimit() {
        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            ByteArrayInputStream(ByteArray(16)).copyToLimited(output, 15)
        }
    }

    @Test fun rejectsInvalidLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            ByteArrayInputStream(byteArrayOf(1)).copyToLimited(ByteArrayOutputStream(), 0)
        }
    }
}
