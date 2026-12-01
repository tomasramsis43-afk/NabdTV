package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Synthetic, local data only: no network and no real IPTV server. */
class M3uParserFileTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun parseFileMatchesParseText() {
        val text = "#EXTM3U\n#EXTINF:-1 group-title=\"أخبار\",قناة الأخبار\nhttp://h/1.ts\nbroken line\n#EXTINF:-1,No url\n"
        val f = tmp.newFile("a.m3u").apply { writeText(text, Charsets.UTF_8) }
        val fromFile = M3uParser.parseFile(f)
        assertEquals(M3uParser.parse(text), fromFile)
        assertEquals("قناة الأخبار", fromFile.single().name)
    }

    @Test fun largeListParsesAllChannels() {
        val n = 50_000
        val f = tmp.newFile("big.m3u")
        f.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("#EXTM3U\n")
            for (i in 0 until n) w.write("#EXTINF:-1 tvg-id=\"c$i\" group-title=\"G${i % 50}\",Channel $i\nhttp://h/$i.ts\n")
        }
        assertEquals(n, M3uParser.parseFile(f).size)
    }

    @Test fun emptyAndGarbageFilesGiveEmptyList() {
        assertEquals(0, M3uParser.parseFile(tmp.newFile("empty.m3u")).size)
        val g = tmp.newFile("garbage.m3u").apply { writeText("\u0000\u0001 not a playlist\n<html>\n") }
        assertEquals(0, M3uParser.parseFile(g).size)
    }

    @Test fun ignoresOversizedLinesWithoutPairingTheirUrl() {
        val huge = "#EXTINF:-1," + "x".repeat(M3uParser.MAX_LINE_CHARS + 100)
        val parsed = M3uParser.parse(sequenceOf(huge, "http://h/orphan.ts", "#EXTINF:-1,Valid", "http://h/valid.ts"))
        assertEquals(1, parsed.size)
        assertEquals("Valid", parsed.single().name)
    }

    @Test fun capsChannelCountForUntrustedPlaylists() {
        val lines = sequence {
            repeat(M3uParser.MAX_CHANNELS + 1) { n ->
                yield("#EXTINF:-1,Channel $n")
                yield("http://h/$n.ts")
            }
        }
        assertEquals(M3uParser.MAX_CHANNELS, M3uParser.parse(lines).size)
    }

    @Test fun parseFileDiscardsOversizedLineWithoutPairingNextUrl() {
        val f = tmp.newFile("oversized.m3u")
        f.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("#EXTM3U\n")
            w.write("#EXTINF:-1," + "x".repeat(M3uParser.MAX_LINE_CHARS + 100) + "\n")
            w.write("http://h/orphan.ts\n")
            w.write("#EXTINF:-1,Valid\nhttp://h/valid.ts\n")
        }
        val parsed = M3uParser.parseFile(f)
        assertEquals(1, parsed.size)
        assertEquals("Valid", parsed.single().name)
    }

    @Test fun skipsOverlongStreamUrlsInsteadOfTruncatingThem() {
        val parsed = M3uParser.parse(sequenceOf(
            "#EXTINF:-1,Long URL",
            "http://h/" + "x".repeat(M3uParser.MAX_URL_CHARS)
        ))
        assertEquals(0, parsed.size)
    }

    @Test fun parseFileSupportsCarriageReturnLineEndings() {
        val f = tmp.newFile("cr-only.m3u").apply {
            writeText("#EXTM3U\r#EXTINF:-1,News\rhttp://h/news.ts\r", Charsets.UTF_8)
        }
        val parsed = M3uParser.parseFile(f)
        assertEquals(1, parsed.size)
        assertEquals("News", parsed.single().name)
    }
}
