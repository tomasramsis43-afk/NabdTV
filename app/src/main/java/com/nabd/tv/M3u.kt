package com.nabd.tv

object M3uParser {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")
    private val headerEpg = Regex("""url-tvg="([^"]+)"""")

    // Keep malformed or hostile playlists from creating unbounded strings or channel objects.
    internal const val MAX_LINE_CHARS = 64 * 1024
    internal const val MAX_CHANNELS = 100_000
    internal const val MAX_FILE_BYTES = 128L * 1024L * 1024L
    internal const val MAX_TOTAL_CHARS = 128L * 1024L * 1024L
    internal const val MAX_URL_CHARS = 8 * 1024
    private const val MAX_ATTRIBUTES = 128
    private const val MAX_ATTRIBUTE_VALUE_CHARS = 4_096
    private val oversizedLine = " ".repeat(MAX_LINE_CHARS + 1)

    fun epgFromHeader(text: String): String? =
        headerEpg.find(text.take(2000))?.groupValues?.get(1)?.split(',')?.firstOrNull()?.trim()

    /** Text after the first comma that is outside quotes, so a quote inside the title (Name "HD") cannot cut it. */
    internal fun displayName(extinf: String): String {
        var inQuote = false
        for (i in extinf.indices) {
            when (extinf[i]) {
                '"' -> inQuote = !inQuote
                ',' -> if (!inQuote) return extinf.substring(i + 1).trim()
            }
        }
        return ""
    }

    fun parse(text: String): List<Channel> = parse(text.lineSequence())

    /**
     * Reads a playlist file with bounded line allocation. A single malicious multi-megabyte line is discarded
     * while it is being read instead of first being allocated by BufferedReader.readLine().
     */
    fun parseFile(file: java.io.File): List<Channel> {
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return emptyList()
        return file.bufferedReader(Charsets.UTF_8).use { reader ->
            parse(sequence {
                while (true) {
                    val line = StringBuilder()
                    var tooLong = false
                    var sawChar = false
                    var eof = false
                    while (true) {
                        val ch = reader.read()
                        if (ch < 0) { eof = true; break }
                        if (ch == '\n'.code) break
                        if (ch == '\r'.code) {
                            reader.mark(1)
                            val next = reader.read()
                            if (next >= 0 && next != '\n'.code) reader.reset()
                            break
                        }
                        sawChar = true
                        if (line.length < MAX_LINE_CHARS) line.append(ch.toChar()) else tooLong = true
                    }
                    if (eof && !sawChar && line.isEmpty()) break
                    yield(if (tooLong) oversizedLine else line.toString())
                    if (eof) break
                }
            })
        }
    }

    /**
     * Parses at most [MAX_CHANNELS] channels and ignores oversized lines. The limits are deliberately
     * high enough for large legitimate IPTV playlists while bounding per-line and aggregate allocations.
     */
    fun parse(lines: Sequence<String>): List<Channel> = parse(lines, MAX_CHANNELS)

    internal fun parse(lines: Sequence<String>, maxChannels: Int): List<Channel> {
        require(maxChannels in 1..MAX_CHANNELS) { "Invalid channel limit" }
        val out = ArrayList<Channel>(minOf(2048, maxChannels))
        var name = ""
        var logo: String? = null
        var group = "Other"
        var tvgId: String? = null
        var days = 0
        var source: String? = null
        var chno = 0
        var rating: String? = null
        var added = 0L
        var pending = false
        var totalChars = 0L
        val iterator = lines.iterator()
        while (iterator.hasNext() && out.size < maxChannels && totalChars < MAX_TOTAL_CHARS) {
            val raw = iterator.next()
            totalChars += raw.length.toLong()
            if (totalChars > MAX_TOTAL_CHARS) break
            if (raw.length > MAX_LINE_CHARS) {
                // Never pair a later URL with metadata from a discarded oversized line.
                pending = false
                continue
            }
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> {
                    val a = LinkedHashMap<String, String>(16)
                    for (match in attr.findAll(line).take(MAX_ATTRIBUTES)) {
                        a[match.groupValues[1].lowercase().take(128)] =
                            match.groupValues[2].take(MAX_ATTRIBUTE_VALUE_CHARS)
                    }
                    logo = a["tvg-logo"]?.take(2_048)?.takeIf { it.isNotBlank() }
                    tvgId = a["tvg-id"]?.take(512)?.takeIf { it.isNotBlank() }
                    group = a["group-title"]?.take(512)?.takeIf { it.isNotBlank() } ?: "Other"
                    days = a["catchup-days"]?.toIntOrNull() ?: 0
                    source = a["catchup-source"]?.take(2_048)?.takeIf { it.isNotBlank() }
                    chno = a["tvg-chno"]?.toIntOrNull() ?: 0
                    rating = a["tn-rating"]?.take(64)?.takeIf { it.isNotBlank() }
                    added = a["tn-added"]?.toLongOrNull() ?: 0L
                    name = displayName(line).take(2_048).ifEmpty { a["tvg-name"]?.take(2_048) ?: "Channel" }
                    pending = true
                }
                line.isNotEmpty() && !line.startsWith("#") && pending -> {
                    if (line.length <= MAX_URL_CHARS) {
                        out += Channel(out.size, name, line, logo, group, tvgId, days, source, chno, rating, added)
                    }
                    pending = false
                }
            }
        }
        return out
    }
}
