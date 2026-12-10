package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCryptoTest {
    // Few iterations keep the test fast; the derivation itself is the same.
    private fun keys(pass: String = "correct horse", uid: String = "uid-1") = SyncCrypto.derive(pass, uid, iterations = 1000)

    @Test fun sealedTextOpensWithTheSameKeyAndDocument() {
        val k = keys()
        val blob = SyncCrypto.seal(k, "secret-password", "doc1")
        assertEquals("secret-password", SyncCrypto.open(k, blob, "doc1"))
    }

    @Test fun ciphertextDoesNotContainThePlainText() {
        val blob = SyncCrypto.seal(keys(), "http://provider.example:8080|alice|hunter2", "doc1")
        assertFalse(blob.contains("provider"))
        assertFalse(blob.contains(SyncCrypto.hex("hunter2".toByteArray())))
    }

    @Test fun sameTextEncryptsDifferentlyEachTime() {
        val k = keys()
        assertNotEquals(SyncCrypto.seal(k, "x", "d"), SyncCrypto.seal(k, "x", "d"))
    }

    @Test(expected = SyncCrypto.WrongKey::class)
    fun wrongPassphraseIsRejected() {
        SyncCrypto.open(keys("other passphrase"), SyncCrypto.seal(keys(), "x", "d"), "d")
    }

    @Test(expected = SyncCrypto.WrongKey::class)
    fun sameDocumentOnAnotherAccountCannotBeOpened() {
        SyncCrypto.open(keys(uid = "uid-2"), SyncCrypto.seal(keys(), "x", "d"), "d")
    }

    @Test(expected = SyncCrypto.WrongKey::class)
    fun blobMovedToAnotherDocumentIsRejected() {
        val k = keys()
        SyncCrypto.open(k, SyncCrypto.seal(k, "x", "doc1"), "doc2")
    }

    @Test(expected = SyncCrypto.WrongKey::class)
    fun tamperedBlobIsRejected() {
        val k = keys()
        val blob = SyncCrypto.seal(k, "hello", "d")
        val flipped = blob.substring(0, blob.length - 1) + (if (blob.last() == '0') '1' else '0')
        SyncCrypto.open(k, flipped, "d")
    }

    @Test(expected = SyncCrypto.WrongKey::class)
    fun garbageIsRejected() { SyncCrypto.open(keys(), "not-hex", "d") }

    @Test fun documentIdIsStableAndHidesTheSourceId() {
        val k = keys()
        val id = SyncCrypto.docId(k, "abc123")
        assertEquals(id, SyncCrypto.docId(k, "abc123"))
        assertNotEquals(id, SyncCrypto.docId(keys("another one"), "abc123"))
        assertFalse(id.contains("abc123"))
        assertEquals(64, id.length)
    }

    @Test fun hexRoundTrips() {
        val b = byteArrayOf(0, 1, -1, 127, -128)
        assertTrue(b.contentEquals(SyncCrypto.unhex(SyncCrypto.hex(b))))
        assertNull(SyncCrypto.unhex("abc"))
    }
}

class SourceSyncTest {
    private fun src(id: String, t: Long, name: String = id, pass: String = "p") =
        SavedSource(id, name, "xtream", "http://$id.example", "u", pass, "", 0, t)

    @Test fun payloadRoundTripsEveryField() {
        val s = SavedSource("id1", "My TV", "m3u", "http://h/list.m3u?password=x", "", "", "⭐", 2, 1234L)
        assertEquals(s, SourceSync.fromPayload(SourceSync.toPayload(s)))
    }

    @Test fun payloadWithUnknownKindIsDropped() {
        val bad = SourceSync.toPayload(src("a", 1)).replace("\"xtream\"", "\"evil\"")
        assertNull(SourceSync.fromPayload(bad))
    }

    @Test fun remoteOnlySourcesAreAdded() {
        val out = SourceSync.merge(listOf(src("a", 1)), listOf(src("b", 5), src("c", 9)), emptySet())
        assertEquals(listOf("a", "c", "b"), out.map { it.id })
    }

    @Test fun newerCopyWinsAndTiesKeepLocal() {
        val out = SourceSync.merge(
            listOf(src("a", 1, "local-a"), src("b", 5, "local-b")),
            listOf(src("a", 2, "remote-a"), src("b", 5, "remote-b")), emptySet()
        )
        assertEquals(listOf("remote-a", "local-b"), out.map { it.name })
    }

    @Test fun locallyDeletedSourcesDoNotComeBack() {
        assertEquals(listOf("a"), SourceSync.merge(listOf(src("a", 1)), listOf(src("gone", 9)), setOf("gone")).map { it.id })
    }

    @Test fun newerRemoteWithoutPasswordKeepsTheLocalPassword() {
        val out = SourceSync.merge(listOf(src("a", 1, pass = "local")), listOf(src("a", 2, "renamed", pass = "")), emptySet())
        assertEquals("renamed", out.single().name)
        assertEquals("local", out.single().pass)
    }
}
