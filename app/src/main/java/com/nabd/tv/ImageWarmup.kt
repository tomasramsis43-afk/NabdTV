package com.nabd.tv

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Lazy lists only compose the cards on screen, so a picture used to start loading when the card was already visible.
 * These helpers look at the cards just past the last visible one and fetch their pictures (and the TMDB lookup that
 * decides which picture a title gets) ahead of time, so the card already has its image when the focus arrives.
 */
private fun warmDisk(ctx: Context, url: String?) {
    if (url.isNullOrBlank()) return
    ctx.imageLoader.enqueue(
        ImageRequest.Builder(ctx).data(url)
            .memoryCachePolicy(CachePolicy.DISABLED)   // only the disk cache is filled: no memory is held for cards nobody sees yet
            .size(coil.size.Size(240, 360))
            .build()
    )
}

private suspend fun warmOne(vm: AppViewModel, ctx: Context, ch: Channel, adaptive: Boolean, landscape: Boolean, thumb: Boolean) {
    // Plain grid cards show the provider picture; only the adaptive (home / detail) cards swap in the TMDB one.
    if (!adaptive || kindOf(ch) == Kind.Live || vm.store.tmdbKey.isBlank()) { warmDisk(ctx, ch.logo); return }
    ArtStore.resolve(vm, ch)
    val art = ArtStore.get(ch)
    val picked = art.pick(landscape)
    warmDisk(ctx, if (thumb && (!landscape || art.natural(landscape))) cardSized(picked) else picked)
}

private suspend fun warmRange(vm: AppViewModel, ctx: Context, items: List<Channel>, last: Int, ahead: Int, adaptive: Boolean, landscape: Boolean, thumb: Boolean) {
    val from = (last + 1).coerceAtLeast(0)
    val to = minOf(items.size, from + ahead)
    if (from >= to) return
    coroutineScope {
        for (i in from until to) launch { runCatching { warmOne(vm, ctx, items[i], adaptive, landscape, thumb) } }
    }
}

@Composable
fun WarmAhead(vm: AppViewModel, state: LazyListState, items: List<Channel>, adaptive: Boolean = true, landscape: Boolean = false, thumb: Boolean = false, ahead: Int = 12) {
    val ctx = LocalContext.current
    LaunchedEffect(state, items) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { last -> warmRange(vm, ctx, items, last, ahead, adaptive, landscape, thumb) }
    }
}

@Composable
fun WarmAhead(vm: AppViewModel, state: LazyGridState, items: List<Channel>, adaptive: Boolean = false, landscape: Boolean = false, thumb: Boolean = false, ahead: Int = 18) {
    val ctx = LocalContext.current
    LaunchedEffect(state, items) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { last -> warmRange(vm, ctx, items, last, ahead, adaptive, landscape, thumb) }
    }
}
