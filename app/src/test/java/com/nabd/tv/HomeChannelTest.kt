package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeChannelTest {
    private fun ch(n: Int, group: String = "News") = Channel(n, "Ch $n", "http://h/live/u/p/$n.ts", null, group)
    private val live = (1..30).map { ch(it) }

    @Test fun favouritesOrderedByRecentWatching() {
        val favs = setOf(live[2].url, live[5].url, live[9].url)
        val recent = listOf(live[9].url, live[1].url, live[5].url)
        val got = HomeChannel.pick(live, favs, recent, { true }).map { it.id }
        assertEquals(listOf(10, 6, 3), got)   // watched most recently first, never-watched favourite last
    }

    @Test fun recentLiveWhenNoFavourites() {
        val recent = listOf(live[4].url, "http://gone/1.ts", live[0].url)
        assertEquals(listOf(5, 1), HomeChannel.pick(live, emptySet(), recent, { true }).map { it.id })
    }

    @Test fun blockedChannelsNeverShown() {
        val favs = live.take(3).map { it.url }.toSet()
        val got = HomeChannel.pick(live, favs, emptyList(), { it.id != 2 }).map { it.id }
        assertEquals(listOf(1, 3), got)
    }

    @Test fun cappedAtMax() {
        val favs = live.map { it.url }.toSet()
        assertEquals(HomeChannel.MAX, HomeChannel.pick(live, favs, emptyList(), { true }).size)
    }
}
