package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistBoundsTest {
    @Test fun appendsWholeEntryWhenItFits() {
        val output = StringBuilder("M3U")
        assertTrue(appendPlaylistEntry(output, "123", maxChars = 6))
        assertEquals("M3U123", output.toString())
    }

    @Test fun refusesEntryWithoutPartiallyAppendingIt() {
        val output = StringBuilder("M3U")
        assertFalse(appendPlaylistEntry(output, "1234", maxChars = 6))
        assertEquals("M3U", output.toString())
    }
}
