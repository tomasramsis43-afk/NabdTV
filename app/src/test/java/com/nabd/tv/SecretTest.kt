package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretTest {
    @Test
    fun emptyPassesThrough() {
        assertEquals("", Secret.enc(""))
        assertEquals("", Secret.dec(""))
    }

    @Test
    fun isEncryptedPrefix() {
        assertFalse(Secret.isEncrypted("plain"))
        // Keystore is unavailable in JVM tests; encryption must fail rather than return plaintext.
        assertThrows(Secret.SecretException::class.java) { Secret.enc("hello") }
        assertNull(Secret.encOrNull("hello"))
    }

    @Test
    fun decOfPlainReturnsPlain() {
        assertEquals("hello", Secret.dec("hello"))
    }
}