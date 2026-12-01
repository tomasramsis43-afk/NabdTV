package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class XtreamLimitsTest {
    @Test fun appendsCompleteRecordsWithinLimit() {
        val target = StringBuilder()
        XtreamLimits.appendRecord(target, "#EXTINF:-1,One\nhttps://example.test/1.ts\n")
        XtreamLimits.appendRecord(target, "#EXTINF:-1,Two\nhttps://example.test/2.ts\n")
        assertEquals(2, target.toString().lineSequence().count { it.startsWith("#EXTINF:") })
    }

    @Test fun rejectsOversizedRecordWithoutPartialAppend() {
        val target = StringBuilder("header")
        val record = "x".repeat(XtreamLimits.MAX_GENERATED_M3U_CHARS)
        assertThrows(IllegalArgumentException::class.java) {
            XtreamLimits.appendRecord(target, record)
        }
        assertEquals("header", target.toString())
    }
}
