package com.nabd.tv

import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Bounded readers for untrusted provider/API responses and subtitle files. */
internal fun ResponseBody.readBytesLimited(maxBytes: Long): ByteArray {
    require(maxBytes > 0) { "Invalid response size limit" }
    val declared = contentLength()
    require(declared < 0 || declared <= maxBytes) { "Response exceeds the $maxBytes-byte limit" }
    val initial = if (declared in 1..8192) declared.toInt() else 8192
    val output = ByteArrayOutputStream(initial)
    byteStream().use { input -> input.copyToLimited(output, maxBytes) }
    return output.toByteArray()
}

internal fun ResponseBody.readUtf8Limited(maxBytes: Long): String =
    String(readBytesLimited(maxBytes), Charsets.UTF_8)

/** Copies at most [maxBytes], including when the stream has no declared length. */
internal fun InputStream.copyToLimited(output: OutputStream, maxBytes: Long): Long {
    require(maxBytes > 0) { "Invalid stream size limit" }
    val buffer = ByteArray(8192)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (total + count > maxBytes) error("Stream exceeds the $maxBytes-byte limit")
        output.write(buffer, 0, count)
        total += count
    }
    return total
}
