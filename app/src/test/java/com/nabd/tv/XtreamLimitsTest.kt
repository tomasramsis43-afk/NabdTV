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

    @Test fun pathSegmentKeepsWorkingLoginsUnchanged() {
        // Logins that already produced valid URLs must give the very same URLs (favourites / history are keyed by URL).
        for (v in listOf("user_123", "john.doe", "a-b", "mail@host.com", "p+ss", "x!y~z", "a:b", "a=b&c", "أحمد"))
            assertEquals(v, XtreamLimits.pathSegment(v))
    }

    @Test fun pathSegmentEscapesCharactersThatBreakThePath() {
        assertEquals("a%2Fb", XtreamLimits.pathSegment("a/b"))
        assertEquals("p%3Fq%23r", XtreamLimits.pathSegment("p?q#r"))
        assertEquals("100%25", XtreamLimits.pathSegment("100%"))
        assertEquals("a%20b", XtreamLimits.pathSegment("a b"))
        assertEquals("a%5Cb", XtreamLimits.pathSegment("a\\b"))
        assertEquals("%252F", XtreamLimits.pathSegment("%2F"))   // a literal "%2F" in a password stays literal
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
