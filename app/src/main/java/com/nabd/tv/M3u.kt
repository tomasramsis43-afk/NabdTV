package com.nabd.tv

object M3uParser {
    private val attr = Regex("""([\\w-]+)="([^"]*)"""")
    private val headerEpg = Regex("""url-tvg="([^"]+)"""")

    // Keep malformed or hostile playlists from creating unbounded strings or channel objects.
    internal const val MAX_LINE_CHARS = 64 * 1024
    internal const val MAX_CHANNELS = 100_000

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

    /** Reads a playlist file line by line, so a huge cached list is never held in memory as one String. */
    fun parseFile(file: java.io.File): List<Channel> = file.useLines(Charsets.UTF_8) { parse(it) }

    /**
     * Parses at most [MAX_CHANNELS] channels and ignores oversized lines. The limits are deliberately
     * high enough for large legitimate IPTV playlists while bounding per-line and aggregate allocations.
     */
    fun parse(lines: Sequence<String>): List<Channel> {
        val out = ArrayList<Channel>(2048)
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
        val iterator = lines.iterator()
        while (iterator.hasNext() && out.size < MAX_CHANNELS) {
            val raw = iterator.next()
            if (raw.length > MAX_LINE_CHARS) {
                // An oversized metadata line must not leave a stale EXTINF pending for a later URL.
                if (raw.startsWith("#EXTINF")) pending = false
                continue
            }
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> {
                    val a = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    logo = a["tvg-logo"]?.takeIf { it.isNotBlank() }
                    tvgId = a["tvg-id"]?.takeIf { it.isNotBlank() }
                    group = a["group-title"]?.takeIf { it.isNotBlank() } ?: "Other"
                    days = a["catchup-days"]?.toIntOrNull() ?: 0
                    source = a["catchup-source"]?.takeIf { it.isNotBlank() }
                    chno = a["tvg-chno"]?.toIntOrNull() ?: 0
                    rating = a["tn-rating"]?.takeIf { it.isNotBlank() }
                    added = a["tn-added"]?.toLongOrNull() ?: 0L
                    name = displayName(line).ifEmpty { a["tvg-name"] ?: "Channel" }
                    pending = true
                }
                line.isNotEmpty() && !line.startsWith("#") && pending -> {
                    out += Channel(out.size, name, line, logo, group, tvgId, days, source, chno, rating, added)
                    pending = false
                }
            }
        }
        return out
    }
}
