package com.nabd.tv

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

private const val MAX_EPG_DOWNLOAD_BYTES = 100L * 1024L * 1024L
private const val MAX_EPG_EXPANDED_BYTES = 300L * 1024L * 1024L
private const val MAX_EPG_CACHE_BYTES = 300L * 1024L * 1024L
private const val MAX_EPG_CACHE_STRING_BYTES = 64 * 1024
private const val MAX_EPG_CACHE_CHANNELS = 100_000
private const val MAX_EPG_CACHE_PROGRAMMES = 1_000_000

/** Throws before a compressed or expanded provider document can exceed its configured byte budget. */
internal class LimitedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var consumed = 0L

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) {
            consumed++
            if (consumed > limit) throw IOException("EPG stream exceeds configured size limit")
        }
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val remaining = limit - consumed
        if (remaining <= 0L) {
            // Probe one byte so an exactly-at-limit stream is accepted, but any additional data is rejected.
            val extra = super.read()
            if (extra < 0) return -1
            consumed++
            throw IOException("EPG stream exceeds configured size limit")
        }
        val count = super.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (count > 0) consumed += count
        return count
    }
}

/** Guide (XMLTV) download, parsing cache and channel matching. Extension functions of [Repo], moved out of Repo.kt unchanged in behaviour. */
/* ───────────── EPG ───────────── */

/** Identifies what the parsed EPG depends on: the file, the channel list and the manual matches. */
private fun Repo.epgSignature(f: File, channels: List<Channel>): String {
    var h = 1125899906842597L
    for (c in channels) { h = 31 * h + c.url.hashCode(); h = 31 * h + (c.tvgId?.hashCode() ?: 0); h = 31 * h + c.name.hashCode() }
    return "${f.lastModified()}:${f.length()}:$h:${store.epgOverrides().hashCode()}"
}

private fun Repo.writeEpgStr(o: DataOutputStream, s: String) {
    val b = s.toByteArray(Charsets.UTF_8)
    require(b.size <= MAX_EPG_CACHE_STRING_BYTES) { "EPG cache string too large" }
    o.writeInt(b.size)
    o.write(b)
}

private fun Repo.readEpgStr(i: DataInputStream): String {
    val length = i.readInt()
    if (length < 0 || length > MAX_EPG_CACHE_STRING_BYTES) throw IOException("Invalid EPG cache string length")
    val b = ByteArray(length)
    i.readFully(b)
    return String(b, Charsets.UTF_8)
}

private fun Repo.writeEpgCache(f: File, sig: String, out: Map<String, List<Prog>>) {
    val tmp = File(f.parentFile, f.name + ".tmp")
    try {
        DataOutputStream(BufferedOutputStream(tmp.outputStream())).use { o ->
            o.writeInt(0x4E504401)
            o.writeUTF(sig)
            o.writeLong(System.currentTimeMillis())
            o.writeInt(out.size)
            for ((u, l) in out) {
                writeEpgStr(o, u)
                o.writeInt(l.size)
                for (p in l) {
                    o.writeLong(p.start)
                    o.writeLong(p.stop)
                    writeEpgStr(o, p.title)
                    writeEpgStr(o, p.desc)
                }
            }
        }
        if (!tmp.renameTo(f)) tmp.delete()
    } catch (_: Exception) {
        // Never delete the previous valid cache because writing a replacement failed.
        tmp.delete()
    }
}

private fun Repo.readEpgCache(f: File, sig: String): Map<String, List<Prog>>? {
    if (!f.exists() || f.length() <= 0L || f.length() > MAX_EPG_CACHE_BYTES) return null
    return try {
        DataInputStream(BufferedInputStream(f.inputStream())).use { i ->
            if (i.readInt() != 0x4E504401 || i.readUTF() != sig) return null
            if (System.currentTimeMillis() - i.readLong() > 6 * 3600_000L) return null
            val n = i.readInt()
            if (n < 0 || n > MAX_EPG_CACHE_CHANNELS) return null
            val m = HashMap<String, List<Prog>>(n)
            var totalProgrammes = 0L
            repeat(n) {
                val u = readEpgStr(i)
                val c = i.readInt()
                if (c < 0 || c > MAX_EPG_CACHE_PROGRAMMES) throw IOException("Invalid EPG cache programme count")
                totalProgrammes += c.toLong()
                if (totalProgrammes > MAX_EPG_CACHE_PROGRAMMES) throw IOException("EPG cache programme limit exceeded")
                val l = ArrayList<Prog>(c)
                repeat(c) { l += Prog(i.readLong(), i.readLong(), readEpgStr(i), readEpgStr(i)) }
                m[u] = l
            }
            m
        }
    } catch (_: Exception) { null }
}

/** Recover a previous guide if the app was interrupted between the backup and replacement renames. */
private fun recoverEpgFile(target: File) {
    val backup = File(target.parentFile, target.name + ".bak")
    if (!target.exists() && backup.exists()) {
        if (!backup.renameTo(target)) throw IOException("Cannot restore previous EPG backup")
    } else if (target.exists() && backup.exists()) {
        backup.delete()
    }
}

/** Preserve the old guide if replacing it with a newly downloaded file fails. */
private fun replaceEpgFile(part: File, target: File) {
    val backup = File(target.parentFile, target.name + ".bak")
    if (backup.exists() && !backup.delete()) throw IOException("Cannot clear previous EPG backup")
    val hadOriginal = target.exists()
    if (hadOriginal && !target.renameTo(backup)) throw IOException("Cannot back up existing EPG file")
    if (part.renameTo(target)) {
        if (backup.exists()) backup.delete()
        return
    }
    if (hadOriginal && !backup.renameTo(target)) {
        throw IOException("EPG replacement failed and previous guide could not be restored")
    }
    throw IOException("Cannot install downloaded EPG file")
}

suspend fun Repo.loadEpg(channels: List<Channel>, force: Boolean): Map<String, List<Prog>> =
    withContext(Dispatchers.IO) {
        if (!store.epgEnabled) return@withContext emptyMap()
        try {
            val f = epgXml()
            recoverEpgFile(f)
            val stale = !f.exists() || System.currentTimeMillis() - f.lastModified() > 6 * 3600_000L
            if ((force || stale) && epgUrl.isNotBlank()) {
                try {
                    val req = Request.Builder().url(epgUrl).header("User-Agent", httpUa).build()
                    // Download to a temp file; enforce the compressed byte limit while streaming.
                    val part = File(f.parentFile, f.name + ".part")
                    try {
                        http.newCall(req).execute().use { r ->
                            val body = r.body
                            if (r.isSuccessful && body != null) {
                                val declaredLength = body.contentLength()
                                if (declaredLength > MAX_EPG_DOWNLOAD_BYTES) {
                                    throw IOException("EPG download exceeds configured size limit")
                                }
                                LimitedInputStream(body.byteStream(), MAX_EPG_DOWNLOAD_BYTES).use { input ->
                                    part.outputStream().use { output ->
                                        val buffer = ByteArray(32 * 1024)
                                        while (true) {
                                            val count = input.read(buffer)
                                            if (count < 0) break
                                            output.write(buffer, 0, count)
                                        }
                                    }
                                }
                                if (part.length() > 0L) replaceEpgFile(part, f)
                            }
                        }
                    } finally {
                        if (part.exists()) part.delete()
                    }
                } catch (e: Exception) { Diag.note("Repo#3", e) }
            }
            if (!f.exists() || f.length() > MAX_EPG_DOWNLOAD_BYTES) return@withContext emptyMap()

            fun open(): InputStream {
                val raw = BufferedInputStream(f.inputStream())
                raw.mark(2)
                val b1 = raw.read()
                val b2 = raw.read()
                raw.reset()
                return if (b1 == 0x1f && b2 == 0x8b) {
                    LimitedInputStream(GZIPInputStream(LimitedInputStream(raw, MAX_EPG_DOWNLOAD_BYTES)), MAX_EPG_EXPANDED_BYTES)
                } else {
                    LimitedInputStream(raw, MAX_EPG_EXPANDED_BYTES)
                }
            }

            val cacheFile = epgParsed()
            val sig = epgSignature(f, channels)
            readEpgCache(cacheFile, sig)?.let { return@withContext it }

            val index = open().use { EpgParser.readChannels(it) }
            val matched = EpgMatcher.match(channels, index, store.epgOverrides())
            val out = HashMap<String, List<Prog>>(matched.size)
            if (matched.isNotEmpty()) {
                val now = System.currentTimeMillis()
                val byXml = open().use { EpgParser.parse(it, matched.values.toSet(), now - 3 * 86_400_000L, now + 36 * 3600_000L) }
                for ((url, xml) in matched) byXml[xml]?.let { out[url] = it }
            }
            writeEpgCache(cacheFile, sig, out)
            out
        } catch (e: Exception) { Diag.note("EPG load", e); emptyMap() }
    }
