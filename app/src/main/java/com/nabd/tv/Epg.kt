package com.nabd.tv

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

/** Streaming XMLTV reader with explicit limits for untrusted provider data. */
object EpgParser {
    internal const val MAX_CHANNELS = 100_000
    internal const val MAX_CHANNEL_NAMES = 200_000
    internal const val MAX_CHANNEL_ID_CHARS = 512
    internal const val MAX_DISPLAY_NAME_CHARS = 256
    internal const val MAX_TITLE_CHARS = 4_096
    internal const val MAX_PROGRAMMES = 1_000_000

    private val fmt = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    }

    /** Disable DTD/entity declarations when supported by the platform parser. */
    private fun newParser(): XmlPullParser = Xml.newPullParser().apply {
        runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
    }

    /** Read at most [maxChars] text characters without using nextText()'s unbounded String accumulation. */
    private fun readTextBounded(parser: XmlPullParser, maxChars: Int): String {
        val out = StringBuilder(minOf(maxChars, 128))
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.TEXT,
                XmlPullParser.CDSECT,
                XmlPullParser.ENTITY_REF,
                XmlPullParser.IGNORABLE_WHITESPACE -> {
                    if (out.length < maxChars) {
                        val text = parser.text.orEmpty()
                        out.append(text, 0, minOf(text.length, maxChars - out.length))
                    }
                }
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return out.toString()
    }

    private fun time(s: String?): Long {
        var t = s?.trim().orEmpty()
        if (t.isEmpty()) return 0L
        if (t.length == 14) t += " +0000"
        return try {
            fmt.get()?.apply { isLenient = false }?.parse(t)?.time ?: 0L
        } catch (e: Exception) { 0L }
    }

    /** Reads an element's text without materialising an arbitrarily large XMLTV title/description. */
    private fun readTextLimited(parser: XmlPullParser, maxChars: Int): String {
        val elementDepth = parser.depth
        val out = StringBuilder(minOf(maxChars, 256))
        while (true) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> {
                    if (out.length < maxChars) {
                        val remaining = maxChars - out.length
                        out.append(parser.text.orEmpty().take(remaining))
                    }
                }
                XmlPullParser.END_TAG -> if (parser.depth == elementDepth) return out.toString()
                XmlPullParser.END_DOCUMENT -> return out.toString()
            }
        }
    }

    class ChannelIndex(val ids: Map<String, String>, val names: Map<String, String>)

    /** Reads only the <channel> entries (they precede the programmes), then stops. */
    fun readChannels(input: InputStream): ChannelIndex {
        val ids = HashMap<String, String>()
        val names = HashMap<String, String>()
        val p = newParser()
        p.setInput(input, null)
        var cur: String? = null
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT && ids.size < MAX_CHANNELS && names.size < MAX_CHANNEL_NAMES) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "channel" -> {
                        cur = p.getAttributeValue(null, "id")?.takeIf { it.isNotBlank() && it.length <= MAX_CHANNEL_ID_CHARS }
                        cur?.let { ids.putIfAbsent(it.lowercase(Locale.ROOT), it) }
                    }
                    "display-name" -> if (cur != null && names.size < MAX_CHANNEL_NAMES) {
                        val n = Classifier.normalize(readTextBounded(p, MAX_DISPLAY_NAME_CHARS))
                        if (n.isNotEmpty()) names.putIfAbsent(n, cur)
                    }
                    "programme" -> return ChannelIndex(ids, names)
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "channel") cur = null
            ev = p.next()
        }
        return ChannelIndex(ids, names)
    }

    fun parse(input: InputStream, wanted: Set<String>, from: Long, to: Long): Map<String, List<Prog>> {
        val map = HashMap<String, MutableList<Prog>>()
        val p = newParser()
        p.setInput(input, null)
        var ch: String? = null
        var start = 0L
        var stop = 0L
        var title: String? = null
        var desc = ""
        var parsedProgrammes = 0
        try {
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT && parsedProgrammes < MAX_PROGRAMMES) {
                if (ev == XmlPullParser.START_TAG) {
                    when (p.name) {
                        "programme" -> {
                            ch = p.getAttributeValue(null, "channel")?.takeIf { it.length <= MAX_CHANNEL_ID_CHARS }
                            start = time(p.getAttributeValue(null, "start"))
                            stop = time(p.getAttributeValue(null, "stop"))
                            title = null
                            desc = ""
                        }
                        "title" -> if (ch != null && title == null) title = readTextBounded(p, MAX_TITLE_CHARS)
                        "desc" -> if (ch != null && desc.isEmpty()) desc = readTextBounded(p, 400)
                    }
                } else if (ev == XmlPullParser.END_TAG && p.name == "programme") {
                    parsedProgrammes++
                    val c = ch
                    val t = title
                    if (c != null && t != null && c in wanted && stop > from && start < to)
                        map.getOrPut(c) { ArrayList() }.add(Prog(start, stop, t.trim(), desc.trim()))
                    ch = null
                }
                ev = p.next()
            }
        } catch (e: org.xmlpull.v1.XmlPullParserException) {
            // Keep programmes read before malformed or truncated XMLTV data.
        }
        return map.mapValues { e -> e.value.sortedBy { it.start }.distinctBy { it.start to it.title } }
    }
}

/** Automatic channel → guide matching (tvg-id first, then fuzzy name), with manual overrides on top. */
object EpgMatcher {
    /** @return channel url → real XMLTV channel id */
    fun match(channels: List<Channel>, index: EpgParser.ChannelIndex, overrides: Map<String, String>): Map<String, String> {
        val out = HashMap<String, String>(channels.size)
        for (c in channels) {
            val ov = overrides[c.url]
            val id = when {
                ov != null -> ov
                c.tvgId != null && index.ids.containsKey(c.tvgId.lowercase(Locale.ROOT)) -> index.ids[c.tvgId.lowercase(Locale.ROOT)]
                else -> index.names[Classifier.normalize(c.name)]
            }
            if (id != null) out[c.url] = id
        }
        return out
    }
}
