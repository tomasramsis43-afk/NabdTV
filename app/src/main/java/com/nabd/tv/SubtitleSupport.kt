package com.nabd.tv

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.Locale

/** Copies external subtitle files into app storage and decodes them on demand. */
object SubtitleFiles {

    private const val DIR = "player_subtitles"
    private const val MAX_SUBTITLE_BYTES = 4L * 1024 * 1024

    fun copy(ctx: Context, uri: Uri, mediaKey: String): ExternalSubtitle? = runCatching {
        val resolver = ctx.contentResolver
        val name = displayName(ctx, uri) ?: "subtitle.srt"
        val ext = name.substringAfterLast('.', "srt").lowercase(Locale.US)
            .takeIf { it in setOf("srt", "vtt", "ass", "ssa", "sub", "txt") } ?: "srt"
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        val safe = name.substringBeforeLast('.').take(40).replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
        val out = File(dir, "${mediaKey.hashCode()}_${System.currentTimeMillis()}_$safe.$ext")
        try {
            resolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyToLimited(it, MAX_SUBTITLE_BYTES) } }
                ?: return null
        } catch (e: Exception) {
            out.delete()
            throw e
        }
        if (out.length() == 0L) { out.delete(); return null }
        ExternalSubtitle(out.absolutePath, name, "auto")
    }.getOrNull()

    /** Saves downloaded subtitle bytes the same way [copy] stores a picked file. */
    fun save(ctx: Context, bytes: ByteArray, name: String, mediaKey: String): ExternalSubtitle? = runCatching {
        if (bytes.isEmpty() || bytes.size > MAX_SUBTITLE_BYTES) return null
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        val safe = name.substringBeforeLast('.').take(40).replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
        val out = File(dir, "${mediaKey.hashCode()}_${System.currentTimeMillis()}_$safe.srt")
        out.writeBytes(bytes)
        ExternalSubtitle(out.absolutePath, name, "auto")
    }.getOrNull()

    fun load(sub: ExternalSubtitle): SubtitleParseResult = runCatching {
        val file = File(sub.path)
        require(file.length() in 1..MAX_SUBTITLE_BYTES) { "Subtitle file is empty or too large" }
        val bytes = file.readBytes()
        val decoded = SubtitleParser.decode(bytes, sub.encoding)
        val cues = SubtitleParser.parse(decoded.text, sub.name)
        SubtitleParseResult(cues, decoded.charset, null)
    }.getOrElse { SubtitleParseResult(emptyList(), sub.encoding, it.message ?: S(R.string.a_6972e282)) }

    /** Re-reads the same file with another encoding (used after the user fixes mojibake). */
    fun reDecode(sub: ExternalSubtitle, encoding: String): SubtitleParseResult =
        load(sub.copy(encoding = encoding))

    private fun displayName(ctx: Context, uri: Uri): String? {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && c.columnCount > 0) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}

data class SubtitleParseResult(val cues: List<SubCue>, val charset: String, val error: String?)

/** Subtitle colours offered by the player (ARGB). */
val SUBTITLE_COLORS = listOf(
    S(R.string.a_ec42045b) to 0xFFFFFFFF.toInt(),
    S(R.string.a_62b07216) to 0xFFFFE066.toInt(),
    S(R.string.a_567fd777) to 0xFF7FE3FF.toInt(),
    S(R.string.a_a6b07639) to 0xFF9CFF9C.toInt(),
    S(R.string.a_836d81cd) to 0xFFFFB3D9.toInt()
)
