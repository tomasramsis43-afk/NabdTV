package com.nabd.tv

import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProviderResponseLimitTest {
    @Test
    fun readsSmallResponse() {
        val body = "playlist".toResponseBody()
        assertEquals("playlist", readBoundedProviderResponse(body, 32))
    }

    @Test
    fun rejectsResponseWhenDeclaredLengthExceedsLimit() {
        val body = "123456".toResponseBody()
        assertThrows(IOException::class.java) {
            readBoundedProviderResponse(body, 5)
        }
    }

    @Test
    fun rejectsChunkedResponseWhenActualBytesExceedLimit() {
        val body = object : ResponseBody() {
            private val data = Buffer().writeUtf8("123456")
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = -1L
            override fun source(): BufferedSource = data
        }
        assertThrows(IOException::class.java) {
            readBoundedProviderResponse(body, 5)
        }
    }

    private fun String.toResponseBody(): ResponseBody =
        toResponseBody("text/plain".toMediaType())
}
