package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoSourcesIdTest {
    @Test fun idsAreStableAndSha256Sized() {
        val first = stableSourceId("xtream", "https://provider.example", "viewer")
        assertEquals(64, first.length)
        assertEquals(first, stableSourceId("xtream", "https://provider.example", "viewer"))
    }

    @Test fun sourceCredentialsAndTypeArePartOfTheIdentity() {
        val base = stableSourceId("xtream", "https://provider.example", "viewer")
        assertNotEquals(base, stableSourceId("m3u", "https://provider.example", "viewer"))
        assertNotEquals(base, stableSourceId("xtream", "https://provider.example", "another"))
        assertNotEquals(base, stableSourceId("xtream", "https://other.example", "viewer"))
        assertTrue(base.all { it in '0'..'9' || it in 'a'..'f' })
    }
}
