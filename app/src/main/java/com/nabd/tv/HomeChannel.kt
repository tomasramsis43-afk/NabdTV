package com.nabd.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The "jolo · Favourites" row on the Android TV home screen (Android 8+): the viewer's favourite live channels, with what is
 * on now from the guide, each tile opening the channel straight away. Falls back to recently watched live channels when there
 * are no favourites. Locked (PIN), hidden and over-age channels never appear: the home screen is outside the app's PIN.
 * Every call is best effort and silent on phones and on launchers without the TV provider.
 */
@SuppressLint("RestrictedApi")   // the TV provider builders are the documented home-screen API but annotated RestrictTo internally
object HomeChannel {
    const val MAX = 20

    /** One tile: what the launcher shows and the url it opens. */
    data class Tile(val url: String, val name: String, val logo: String?, val now: Prog?)

    /**
     * Pure selection (unit tested): favourites first, ordered by most recently watched, then by list order; without favourites,
     * the recently watched live channels. Only live channels that [allowed] accepts; at most [max].
     */
    fun pick(
        live: List<Channel>,
        favourites: Set<String>,
        recentLive: List<String>,
        allowed: (Channel) -> Boolean,
        max: Int = MAX
    ): List<Channel> {
        val byUrl = live.associateBy { it.url }
        val rank = recentLive.withIndex().associate { (i, u) -> u to i }
        val base = if (favourites.isNotEmpty()) {
            live.filter { it.url in favourites }.sortedBy { rank[it.url] ?: Int.MAX_VALUE }
        } else {
            recentLive.mapNotNull { byUrl[it] }
        }
        return base.asSequence().filter(allowed).distinctBy { it.url }.take(max).toList()
    }

    /**
     * What happened at the last sync, shown under the setting so the viewer can see why the row is (not) there.
     * Stored as "code" or "code:detail": ok:N, hidden:N (made but switched off on the launcher), empty, noprovider, old, off, err:message.
     */
    fun statusText(ctx: Context, raw: String): String {
        val code = raw.substringBefore(':')
        val detail = raw.substringAfter(':', "")
        return when (code) {
            "ok" -> Lang.str(ctx, R.string.home_status_ok, detail)
            "hidden" -> Lang.str(ctx, R.string.home_status_hidden, detail)
            "empty" -> Lang.str(ctx, R.string.home_status_empty)
            "noprovider" -> Lang.str(ctx, R.string.home_status_noprovider)
            "old" -> Lang.str(ctx, R.string.home_status_old)
            "off" -> Lang.str(ctx, R.string.home_status_off)
            "err" -> Lang.str(ctx, R.string.home_status_err, detail)
            else -> Lang.str(ctx, R.string.home_status_none)
        }
    }

    /** True when the row exists but the launcher has it switched off (the viewer can be asked to add it). */
    fun canAskToShow(store: Store): Boolean = Build.VERSION.SDK_INT >= 26 && store.homeChannelId >= 0 && store.homeChannelStatus.startsWith("hidden")

    /** The system dialog "Add jolo to the home screen?" (Android TV launcher); null when there is no row yet. */
    fun askToShowIntent(store: Store): Intent? {
        if (Build.VERSION.SDK_INT < 26) return null
        val id = store.homeChannelId.takeIf { it >= 0 } ?: return null
        return Intent(TvContractCompat.ACTION_REQUEST_CHANNEL_BROWSABLE).putExtra(TvContractCompat.EXTRA_CHANNEL_ID, id)
    }

    /** Rebuilds the row from the current lists. Call off the main thread. */
    fun sync(ctx: Context, store: Store, channels: List<Channel>, epg: Map<String, List<Prog>>) {
        if (Build.VERSION.SDK_INT < 26) { store.homeChannelStatus = "old"; return }
        if (!isTelevision(ctx)) return
        runCatching {
            if (!store.homeChannel) { remove(ctx, store); store.homeChannelStatus = "off"; return }
            if (!hasTvProvider(ctx)) { store.homeChannelStatus = "noprovider"; return }
            val parental = Parental(store)   // a fresh, locked instance: an unlocked session never leaks to the home screen
            val hidden = store.hiddenChannels
            val live = channels.filter { kindOf(it) == Kind.Live }
            val recent = store.history().filter { it.kind == Kind.Live }.map { it.url }
            val now = System.currentTimeMillis()
            val tiles = pick(live, store.favorites, recent, { c ->
                c.url !in hidden && parental.visible(c) && !(store.hasPin && c.group in store.lockedGroups)
            }).map { c -> Tile(c.url, c.name, c.logo, VmLogic.nowNext(epg[c.url], now).first) }
            if (tiles.isEmpty()) { publish(ctx, store, tiles); store.homeChannelStatus = "empty"; return }
            publish(ctx, store, tiles)
            store.homeChannelStatus = (if (isBrowsable(ctx, store.homeChannelId)) "ok:" else "hidden:") + tiles.size
        }.onFailure {
            Diag.note("homeChannel", it)
            store.homeChannelStatus = "err:" + (it.message ?: it.javaClass.simpleName).take(120)
        }
    }

    private fun hasTvProvider(ctx: Context): Boolean =
        ctx.contentResolver.acquireContentProviderClient(TvContractCompat.AUTHORITY)?.let { it.close(); true } ?: false

    /** Whether the launcher shows our channel (the viewer can switch app rows off in "Customize channels"). */
    private fun isBrowsable(ctx: Context, id: Long): Boolean {
        if (id < 0) return false
        return runCatching {
            ctx.contentResolver.query(TvContractCompat.buildChannelUri(id), arrayOf(TvContractCompat.Channels.COLUMN_BROWSABLE), null, null, null)
                ?.use { c -> c.moveToFirst() && c.getInt(0) == 1 }
        }.getOrNull() ?: true   // unreadable: do not claim it is hidden
    }

    fun remove(ctx: Context, store: Store) {
        if (Build.VERSION.SDK_INT < 26) return
        val id = store.homeChannelId
        if (id < 0) return
        runCatching { PreviewChannelHelper(ctx).deletePreviewChannel(id) }
        store.homeChannelId = -1L
    }

    @SuppressLint("RestrictedApi")
    private fun publish(ctx: Context, store: Store, tiles: List<Tile>) {
        val helper = PreviewChannelHelper(ctx)
        var id = store.homeChannelId
        if (id >= 0 && helper.getPreviewChannel(id) == null) id = -1L   // app data restored / launcher reset
        if (tiles.isEmpty()) { if (id >= 0) remove(ctx, store); return }
        val channel = PreviewChannel.Builder()
            .setDisplayName(Lang.str(ctx, R.string.home_channel_name))
            .setAppLinkIntent(appIntent(ctx))
            .setInternalProviderId("jolo_favourites")
            .apply { appIcon(ctx)?.let { setLogo(it) } }
            .build()
        if (id < 0) {
            // The first channel of an app is added to the home screen without asking; the viewer can remove it there.
            id = helper.publishDefaultChannel(channel)
            store.homeChannelId = id
        } else {
            helper.updatePreviewChannel(id, channel)
        }

        // Diff by our own id, so unchanged tiles keep their place and focus on the launcher.
        val existing = HashMap<String, Long>()
        ctx.contentResolver.query(
            TvContractCompat.buildPreviewProgramsUriForChannel(id),
            arrayOf(BaseColumns._ID, TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID),
            null, null, null
        )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { existing[it] = c.getLong(0) } }

        val keep = HashSet<String>()
        tiles.forEachIndexed { i, t ->
            val key = WatchNext.keyOf(t.url)
            keep += key
            val p = program(ctx, id, t, key, weight = tiles.size - i)
            val pid = existing[key]
            if (pid != null) helper.updatePreviewProgram(pid, p) else helper.publishPreviewProgram(p)
        }
        existing.filterKeys { it !in keep }.values.forEach { runCatching { helper.deletePreviewProgram(it) } }
    }

    @SuppressLint("RestrictedApi")
    private fun program(ctx: Context, channelId: Long, t: Tile, key: String, weight: Int): PreviewProgram {
        val b = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL)
            .setLive(true)
            .setTitle(t.name)
            .setInternalProviderId(key)
            .setWeight(weight)
            .setIntent(WatchNext.resumeIntent(ctx, t.url))
        t.now?.let { p ->
            val until = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(p.stop))
            b.setDescription(Lang.str(ctx, R.string.home_channel_until, p.title, until))
            b.setStartTimeUtcMillis(p.start).setEndTimeUtcMillis(p.stop)
        }
        t.logo?.takeIf { it.startsWith("http") }?.let {
            val uri = Uri.parse(it)
            b.setPosterArtUri(uri).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_1_1).setLogoUri(uri)
        }
        return b.build()
    }

    private fun appIntent(ctx: Context): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("jolo://resume")).setPackage(ctx.packageName)

    private fun appIcon(ctx: Context) = runCatching {
        ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)?.toBitmap(160, 160)
    }.getOrNull()
}
