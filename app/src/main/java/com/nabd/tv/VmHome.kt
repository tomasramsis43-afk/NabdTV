package com.nabd.tv

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Functions of [AppViewModel] (moved out of AppViewModel.kt unchanged in behaviour; the state they use stays in the ViewModel). */
/* ───────── home shelves ───────── */
internal fun AppViewModel.histChannel(h: HistoryEntry) = Channel(-1, h.name, h.url, h.logo, h.group)

/**
 * "Recently watched" shelf, newest first: finished movies, and ONE card per series - only when at least one whole season is finished.
 * A series with every season finished has no badge; otherwise the badge lists the finished seasons. Single finished episodes never get a card.
 * A series whose episode list is not loaded yet waits (see [loadFinishedSeriesLists]).
 */
internal fun AppViewModel.recentlyWatched(limit: Int = 20): Pair<List<Channel>, Map<String, String>> {
    val items = ArrayList<Channel>()
    val badges = HashMap<String, String>()
    val seen = HashSet<String>()
    for (h in history.filter { it.kind != Kind.Live && it.finished }.sortedByDescending { it.last }) {
        val meta = store.epMeta(h.url) ?: legacyMeta(h)
        if (meta == null) {
            if (h.kind == Kind.Movie && parental.visible(histChannel(h))) items += histChannel(h)
            continue   // an episode that cannot be placed in a series: no card of its own
        }
        if (!seen.add(meta.seriesUrl)) continue
        val eps = epListCache[meta.seriesUrl] ?: continue
        val (done, total) = VmLogic.finishedSeasons(eps) { historyByUrl[it]?.finished == true }
        if (done.isEmpty()) continue
        val s = series.firstOrNull { it.url == meta.seriesUrl } ?: Channel(-1, meta.seriesName, meta.seriesUrl, h.logo, h.group)
        if (!parental.visible(s)) continue
        items += s
        if (done.size < total) badges[s.url] = tx(R.string.done_seasons, done.joinToString(", "))
        if (items.size >= limit) break
    }
    return items to badges
}

/** Loads (once per series, in the background) the episode lists of series with finished episodes, then refreshes the shelves. */
internal fun AppViewModel.loadFinishedSeriesLists() {
    if (!hasXtream) return
    val urls = history.filter { it.kind == Kind.Series && it.finished }
        .mapNotNull { (store.epMeta(it.url) ?: legacyMeta(it))?.seriesUrl }.distinct()
        .filter { it !in epListCache && doneListsTried.add(it) }.take(30)
    if (urls.isEmpty()) return
    viewModelScope.launch {
        var changed = false
        for (u in urls) {
            val sid = u.removePrefix("series:").toIntOrNull() ?: continue
            try {
                val l = repo.loadEpisodes(sid)
                if (l.isNotEmpty()) { epListCache[u] = l; changed = true }
            } catch (e: Exception) { doneListsTried.remove(u); Diag.note("VmHome#done", e) }
        }
        if (changed) bump()
    }
}

/** Loads the TMDB charts (cached 6 h). Call again with [force] after the key changes. */
fun AppViewModel.refreshTmdbCharts(force: Boolean = false) {
    val key = store.tmdbKey
    if (key.isBlank()) { tmdbCharts = null; return }
    if (!force && tmdbCharts != null && System.currentTimeMillis() - chartsAt < 6 * 3_600_000L) return
    viewModelScope.launch {
        val c = withContext(Dispatchers.IO) { runCatching { TmdbCharts.load(key) }.getOrNull() }
        if (c != null) { tmdbCharts = c; chartsAt = System.currentTimeMillis(); TmdbCharts.save(ctx, c, chartsAt) }
        else if (force) tmdbCharts = null
    }
}

/** Loads the "coming soon" lists (cached 6 h). Call again with [force] after the key changes. */
fun AppViewModel.refreshUpcoming(force: Boolean = false) {
    val key = store.tmdbKey
    if (key.isBlank()) { upcomingRaw = emptyList(); return }
    if (!force && upcomingRaw.isNotEmpty() && System.currentTimeMillis() - upcomingAt < 6 * 3_600_000L) return
    viewModelScope.launch {
        val l = withContext(Dispatchers.IO) { runCatching { Upcoming.load(key, Lang.code) }.getOrNull() }
        if (l != null) { upcomingRaw = l; upcomingAt = System.currentTimeMillis(); Upcoming.save(ctx, l, upcomingAt) }
        else if (force) upcomingRaw = emptyList()
    }
}

suspend fun AppViewModel.loadHomeInfo(c: Channel) {
    if (homeInfoUrl == c.url) return
    homeInfoUrl = c.url; homeInfo = null
    val k = kindOf(c)
    if (k != Kind.Live) homeInfo = runCatching { repo.vodInfo(c, k) }.getOrNull()
}

/** Poster + backdrop for [c] from caches / TMDB only (never hits the provider's API), for the adaptive image system. */
suspend fun AppViewModel.artworkFor(c: Channel, kind: Kind): Pair<String?, String?> = withContext(Dispatchers.IO) {
    val info = repo.cachedInfo(c, kind)
    val year = info?.year?.toIntOrNull()
    // Both lookups run side by side (they used to run one after the other, doubling the wait before a card got its picture).
    kotlinx.coroutines.coroutineScope {
        val b = async { info?.backdrop ?: runCatching { Artwork.backdrop(c.name, kind, year)?.url }.getOrNull() }
        val p = async { info?.poster ?: runCatching { Artwork.poster(c.name, kind, year)?.url }.getOrNull() }
        p.await() to b.await()
    }
}

/**
 * Home recommendations. The last result is kept on the device and shown at once on the next launch while the fresh
 * one is computed in the background. Only plain values are read off the main thread (raw lists + a snapshot of
 * history / favourites), never derived Compose state.
 */
internal fun AppViewModel.refreshMatches() {
    val e = epg; val l = liveList
    if (e.isEmpty() || l.isEmpty()) { if (matches.isNotEmpty()) matches = emptyList(); return }
    viewModelScope.launch {
        val r = withContext(Dispatchers.Default) { runCatching { Matches.detect(e, l, System.currentTimeMillis()) }.getOrDefault(emptyList()) }
        matches = r
    }
}

internal fun AppViewModel.refreshRecs() {
    val a = all; val m = movies; val sr = series
    val h = history; val f = favs; val lk = liked; val dl = disliked
    viewModelScope.launch {
        val file = recsFile
        if (recs.isEmpty() && because == null) {
            val restored = withContext(Dispatchers.Default) { runCatching { readRecsSnapshot(file, a + m + sr) }.getOrNull() }
            if (restored != null && recs.isEmpty() && because == null) { recs = restored.first; because = restored.second }
        }
        val (r, b) = withContext(Dispatchers.Default) {
            val pool = (a + m + sr).filter { parental.visible(it) }
            Recommender.recommend(pool, h, f, 24, liked = lk, disliked = dl) to Recommender.becauseYouWatched(pool, h, 20)
        }
        recs = r; because = b
        withContext(Dispatchers.IO) { runCatching { writeRecsSnapshot(file, r, b) } }
    }
}

internal fun AppViewModel.writeRecsSnapshot(file: java.io.File, r: List<Channel>, b: Pair<String, List<Channel>>?) {
    val o = org.json.JSONObject()
    o.put("recs", org.json.JSONArray(r.map { it.url }))
    if (b != null) { o.put("becauseTitle", b.first); o.put("because", org.json.JSONArray(b.second.map { it.url })) }
    file.writeText(o.toString())
}

internal fun AppViewModel.readRecsSnapshot(file: java.io.File, pool: List<Channel>): Pair<List<Channel>, Pair<String, List<Channel>>?>? {
    if (!file.exists() || pool.isEmpty()) return null
    val o = org.json.JSONObject(file.readText())
    val byUrl = HashMap<String, Channel>(pool.size * 2)
    for (c in pool) byUrl[c.url] = c
    fun urls(key: String): List<Channel> {
        val arr = o.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { byUrl[arr.optString(it)] }.filter { parental.visible(it) }
    }
    val r = urls("recs")
    val bl = urls("because")
    val bt = o.optString("becauseTitle")
    return r to (if (bl.isNotEmpty() && bt.isNotBlank()) bt to bl else null)
}
