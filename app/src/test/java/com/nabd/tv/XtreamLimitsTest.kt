package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class XtreamLimitsTest {
    @Test fun rejectsPathTraversalIdentifiersAndNormalizesExtensions() {
        org.junit.Assert.assertTrue(XtreamLimits.isSafeId("12345"))
        org.junit.Assert.assertTrue(XtreamLimits.isSafeId("season_2-ep1"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeId("../episode"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeId("id/../../file"))
        assertEquals("mkv", XtreamLimits.safeExtension("mkv"))
        assertEquals("mp4", XtreamLimits.safeExtension("../../payload"))
    }

    @Test fun boundsProviderBaseAndCredentials() {
        org.junit.Assert.assertTrue(XtreamLimits.isSafeProviderBase("https://provider.example:8080"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeProviderBase("file:///etc/passwd"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeProviderBase("https://"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeProviderBase("https://provider.example?next=/evil"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeProviderBase("https://provider.example/\nmalicious"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeProviderBase("https://" + "a".repeat(XtreamLimits.MAX_PROVIDER_BASE_CHARS)))

        org.junit.Assert.assertTrue(XtreamLimits.isSafeCredential("user_123"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeCredential("bad\ncredential"))
        org.junit.Assert.assertFalse(XtreamLimits.isSafeCredential("x".repeat(XtreamLimits.MAX_CREDENTIAL_CHARS + 1)))
    }

    @Test fun sanitizesM3uAttributesAndRemovesControlCharacters() {
        assertEquals("Sports 'One'  Channel", XtreamLimits.sanitizeAttribute("Sports \"One\"\r\nChannel"))
        assertEquals("ab", XtreamLimits.sanitizeAttribute("abcdef", maxChars = 2))
    }

    @Test fun appendsCompleteRecordsWithinLimit() {
        val target = StringBuilder()
        XtreamLimits.appendRecord(target, "#EXTINF:-1,One\nhttps://example.test/1.ts\n")
        XtreamLimits.appendRecord(target, "#EXTINF:-1,Two\nhttps://example.test/2.ts\n")
        assertEquals(2, target.toString().lineSequence().count { it.startsWith("#EXTINF:") })
    }

    @Test fun rejectsOversizedRecordWithoutPartialAppend() {
        val target = StringBuilder("header")
        val record = "x".repeat(5)
        assertThrows(IllegalArgumentException::class.java) {
            XtreamLimits.appendRecord(target, record, maxChars = 10)
        }
        assertEquals("header", target.toString())
    }
}
