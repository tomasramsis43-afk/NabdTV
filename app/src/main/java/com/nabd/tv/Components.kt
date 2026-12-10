package com.nabd.tv

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

fun hm(t: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))

fun dayHm(t: Long): String =
    java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale("ar")).format(java.util.Date(t))

/** Button that works with both touch and D-pad. Same shape and colors on every device; target size adapts. */
@Composable
fun MBtn(
    text: String,
    filled: Boolean = true,
    modifier: Modifier = Modifier,
    tint: Color = AccentFill,
    icon: Ic? = null,
    description: String? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(Radius.small)
    val pad = PaddingValues(horizontal = if (text.isEmpty() && icon != null) 14.dp else 18.dp, vertical = 0.dp)
    var focused by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (focused) 1.05f else 1f, tween(130), label = "btnZoom")
    val m = modifier.heightIn(min = LocalDevice.current.control).scale(sc).onFocusChanged { focused = it.isFocused }
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
    @Composable fun label(color: Color) {
        if (icon != null) NIcon(icon, color, 20.dp)
        if (icon != null && text.isNotEmpty()) Spacer(Modifier.width(8.dp))
        if (text.isNotEmpty()) androidx.compose.material3.Text(text, maxLines = 1, fontWeight = if (color == OnAccent) FontWeight.SemiBold else null, color = color)
    }
    // A white ring is the one thing that always reads at TV distance, whatever the tint underneath.
    val ring = if (focused) BorderStroke(2.dp, Color.White) else null
    if (filled) Button(
        onClick = onClick, modifier = m, shape = shape, contentPadding = pad,
        border = ring,
        colors = ButtonDefaults.buttonColors(containerColor = tint, contentColor = OnAccent)
    ) { label(OnAccent) }
    else OutlinedButton(
        onClick = onClick, modifier = m, shape = shape, contentPadding = pad,
        border = ring ?: BorderStroke(1.dp, if (tint == AccentFill) Hairline else tint.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (focused) Color(0x2EFFFFFF) else GlassFill, contentColor = Ink
        )
    ) { label(Ink) }
}

/** Round glass icon button (header actions). */
@Composable
fun IconBtn(ic: Ic, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Ink, size: androidx.compose.ui.unit.Dp? = null) {
    var focused by remember { mutableStateOf(false) }
    val d = LocalDevice.current
    Box(
        modifier.size(size ?: d.control).onFocusChanged { focused = it.isFocused }
            .glass(CircleShape, focused = focused)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { NIcon(ic, tint, 22.dp) }
}

/** Glass search pill. On touch devices it can fill the available width; on TV it stays compact until used. */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, fillWidth: Boolean = false) {
    val d = LocalDevice.current
    // TV: landing on the field with the D-pad only highlights it; typing (keyboard) starts when OK is pressed.
    val remote = d.tv
    var fieldFocused by remember { mutableStateOf(false) }
    var pillFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(!remote) }
    val inputFocus = remember { FocusRequester() }
    val focused = fieldFocused || pillFocused
    LaunchedEffect(editing) { if (remote && editing) runCatching { inputFocus.requestFocus() } }
    val w by animateDpAsState(if (focused || value.isNotEmpty()) 230.dp else 130.dp, tween(160), label = "searchW")
    val shape = RoundedCornerShape(Radius.pill)
    Row(
        (if (fillWidth) modifier.fillMaxWidth() else modifier.width(w)).height(d.control)
            .then(if (remote) Modifier.onFocusChanged { pillFocused = it.isFocused }.clickable { editing = true } else Modifier)
            .glass(shape, focused = focused).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NIcon(Ic.Search, TextSecondary, 18.dp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(tr(R.string.search_hint), color = TextSecondary, fontSize = 13.sp, maxLines = 1)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = Ink, fontSize = 14.sp),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth()
                    .focusRequester(inputFocus)
                    .focusProperties { canFocus = editing }
                    .onFocusChanged { fieldFocused = it.isFocused; if (remote && !it.isFocused) editing = false }
            )
        }
        if (value.isNotEmpty()) {
            Box(Modifier.size(28.dp).clip(CircleShape).clickable { onChange("") }, contentAlignment = Alignment.Center) {
                NIcon(Ic.Close, TextSecondary, 14.dp)
            }
        }
    }
}

/** Keeps the screen awake while this composable is shown (otherwise it dims after 15–30 s of no touch). */
@Composable
fun KeepScreenOn() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        var c: android.content.Context = ctx
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        val w = (c as? android.app.Activity)?.window
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/**
 * Glass tile: translucent fill, white edge, clear accent ring + smooth zoom on focus.
 * Works with touch, D-pad and long-press. [onFocused] / [focusRequester] let screens remember and restore the focused item.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Focusable(
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    zoom: Float = 1.05f,
    shape: Shape = RoundedCornerShape(Radius.small),
    onFocused: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (focused) zoom else 1f, tween(160), label = "zoom")
    Column(
        modifier
            .scale(sc)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused?.invoke() }
            .then(if (focused) Modifier.softShadow(shape, 14.dp) else Modifier)
            .glass(shape, focused = focused, selected = selected)
            .remoteLongPress(onLongClick)
            // Screen readers (TalkBack) announce it as a button and say whether it is the selected tab / item.
            .semantics { this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button),
        content = content
    )
}

@Composable
fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Focusable(selected = selected, onClick = onClick, zoom = 1.06f) {
        Text(
            label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Accent else Ink,
            modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = LocalDevice.current.control)
                .wrapContentHeight(Alignment.CenterVertically),
            maxLines = 1
        )
    }
}

@Composable
fun HealthDot(h: Health) {
    val c = when (h) { Health.Ok -> Ok; Health.Slow -> Warn; Health.Dead -> Danger; else -> Color.Transparent }
    if (h != Health.Unknown) Box(Modifier.size(8.dp).clip(CircleShape).background(c))
}

/** Returns a requester that grabs focus once if this card was the focused one when the user left the list. */
@Composable
fun rememberCardFocus(vm: AppViewModel, key: String): FocusRequester {
    val fr = remember { FocusRequester() }
    DisposableEffect(key) {
        vm.cardFocus[key] = fr
        onDispose { if (vm.cardFocus[key] === fr) vm.cardFocus.remove(key) }
    }
    return fr
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun LiveCard(vm: AppViewModel, ch: Channel, modifier: Modifier = Modifier) {
    val d = LocalDevice.current
    val locked = vm.parental.needsPin(ch)
    val key = ch.url + ch.id
    val fr = rememberCardFocus(vm, key)
    Focusable(
        onClick = { vm.open(ch) }, onLongClick = { vm.channelMenu(ch) },
        onFocused = { vm.lastFocusKey = key }, focusRequester = fr,
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = ch.name }, zoom = 1.04f,
        shape = RoundedCornerShape(Radius.poster)
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (ch.number > 0) "${ch.number}" else "", fontSize = 12.sp, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (ch.hasCatchup) Text("↺", fontSize = 12.sp, color = Accent)
                    if (locked) Text("🔒", fontSize = 12.sp)
                    HealthDot(vm.health.state(ch.url))
                }
            }
            Box(Modifier.fillMaxWidth().height(if (d.tv) 56.dp else 46.dp), contentAlignment = Alignment.Center) {
                // Same retry-once handling as the poster cards: a logo that failed on a flaky link is asked for again instead of staying empty.
                val chain = rememberImageChain(remember(ch.logo) { listOfNotNull(ch.logo).filter { it.isNotBlank() } })
                val req = chain.request()
                if (!chain.exhausted && req != null) AsyncImage(
                    model = req, contentDescription = null, contentScale = ContentScale.Fit,
                    onError = { chain.fail() }, modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                Text(
                    (if (ch.url in vm.favs) "★ " else "") + ch.name,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Ink
                )
            }
            val (now, _) = vm.nowNext(ch)
            Text(now?.title ?: " ", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Accent)
            if (now != null) {
                val pct = ((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Hairline)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(pct).background(Accent))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    vm: AppViewModel,
    ch: Channel,
    modifier: Modifier = Modifier,
    focusKey: String = ch.url + ch.id,
    onFocusExtra: (() -> Unit)? = null,
    tmdbArt: TmdbArt? = null,   // clean TMDB backdrop + TMDB rating (used for the wide card)
    adaptive: Boolean = false,  // true = card follows the screen orientation: portrait poster (2:3) / landscape backdrop (16:9)
    rank: Int? = null,          // trending position: drawn inside the card, bottom-left
    badge: String? = null,      // small text chip, bottom-left (e.g. "Season 1, 2" on a finished series)
    badgeAccent: Boolean = false  // accent-coloured chip (e.g. a new episode)
) {
    val progress = vm.historyByUrl[ch.url]?.progress ?: 0f
    val locked = vm.parental.needsPin(ch)
    LaunchedEffect(ch.url) { if (vm.store.tmdbKey.isNotBlank()) TmdbRatings.resolve(ch) }
    val fr = rememberCardFocus(vm, focusKey)
    var focused by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (focused) 1.045f else 1f, tween(150), label = "posterZoom")
    val shape = RoundedCornerShape(Radius.poster)
    val d = LocalDevice.current
    val wide = adaptive && !d.portrait && kindOf(ch) != Kind.Live
    if (adaptive) LaunchedEffect(ch.url, tmdbArt?.image) { tmdbArt?.let { ArtStore.put(ch, backdrop = it.image) } }

    Column(modifier.fillMaxWidth().semantics { contentDescription = ch.name }) {   // screen readers still announce a hidden title
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide || (!adaptive && tmdbArt != null)) 16f / 9f else 2f / 3f)
                .scale(sc)
                .then(if (focused) Modifier.softShadow(shape, 18.dp) else Modifier)
                .focusRequester(fr)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) { vm.lastFocusKey = focusKey; onFocusExtra?.invoke() }
                }
                .clip(shape)
                .background(SurfHigh)
                .semantics(mergeDescendants = true) { contentDescription = ch.name }   // screen readers announce the title
                .remoteLongPress { vm.channelMenu(ch) }
                .colorKeys(vm, ch)
                .combinedClickable(onClick = { vm.open(ch) }, onLongClick = { vm.channelMenu(ch) })
        ) {
            if (adaptive && kindOf(ch) != Kind.Live) {
                AdaptiveArtImage(vm, ch, landscape = wide, modifier = Modifier.fillMaxSize(), cropFallback = true, thumb = !d.tv)
            } else {
                val chain = rememberImageChain(remember(tmdbArt?.image, ch.logo) { listOfNotNull(tmdbArt?.image, ch.logo).filter { it.isNotBlank() }.distinct() })
                val req = chain.request()
                if (chain.exhausted || req == null) ArtPlaceholder(ch.name) else AsyncImage(
                    model = req, contentDescription = null,
                    onError = { chain.fail() },
                    contentScale = if (kindOf(ch) == Kind.Live) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (kindOf(ch) == Kind.Live) Modifier.padding(6.dp) else Modifier)
                )
            }
            // Clean artwork: no title wordmark and no dark wash anywhere over the picture.
            val tmdbOn = vm.store.tmdbKey.isNotBlank()
            // TMDB is the only source of the number when a key is set; the provider's own value is used only when there is no key at all.
            (if (tmdbArt != null && (wide || !adaptive)) tmdbArt.rating else if (tmdbOn) TmdbRatings.get(ch.url) else ratingBadge(ch))?.let { r -> RatingPill(r, Modifier.align(Alignment.TopEnd).padding(6.dp)) }
            Row(
                Modifier.align(Alignment.TopStart).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                if (ch.url in vm.favs) Text("★", fontSize = 12.sp, color = Accent2)
                if (locked) Text("🔒", fontSize = 12.sp)
            }
            vm.versionCounts[ch.url]?.takeIf { it > 1 && kindOf(ch) != Kind.Live }?.let { n ->
                MetaChip("×$n", modifier = Modifier.align(Alignment.BottomEnd).padding(start = 6.dp, end = 6.dp, bottom = if (progress > 0.02f) 9.dp else 6.dp))
            }
            badge?.let { MetaChip(it, fg = if (badgeAccent) Color(0xFF101522) else Color(0xFFE7E9F2), bg = if (badgeAccent) Accent else Color(0x26FFFFFF), modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, end = 6.dp, bottom = if (progress > 0.02f) 9.dp else 6.dp)) }
            if (progress > 0.02f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Accent))
                }
            }
            if (rank != null) {
                // Trend number: inside the card on the physical left (same in Arabic and English layouts).
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
                ) {
                    Box(Modifier.matchParentSize()) {
                        Text(
                            "$rank", fontSize = if (d.tv) 44.sp else 34.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false,
                            style = androidx.compose.ui.text.TextStyle(
                                color = Color.White,
                                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.75f), androidx.compose.ui.geometry.Offset(0f, 3f), 10f)
                            ),
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 9.dp, bottom = 5.dp)
                        )
                    }
                }
            }
            if (focused) Box(Modifier.matchParentSize().border(2.dp, Accent, shape))
        }
        // Option "hide names under posters": movies and series only; live channels always keep their name.
        if (!(vm.hidePosterTitles && kindOf(ch) != Kind.Live)) Text(
            ch.name,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontSize = if (d.tv) 13.sp else 12.sp, lineHeight = if (d.tv) 16.sp else 15.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = Ink,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 2.dp).heightIn(min = if (d.tv) 34.dp else 30.dp)
        )
    }
}

/** Compact rating badge used on posters and hero frames. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun RatingPill(rating: String, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC05060A)).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("★", fontSize = 12.sp, color = Accent2)
        Spacer(Modifier.width(3.dp))
        Text(rating, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/** Small piece of metadata on a hero / detail frame. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MetaChip(
    text: String,
    fg: Color = Color(0xFFE7E9F2),
    bg: Color = Color(0x26FFFFFF),
    modifier: Modifier = Modifier
) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(7.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** Overlay used for the PIN pad, the context menu and the text prompt. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun GlassDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.ignoreHeldOk().softShadow(shape, 24.dp).clip(shape)
                .background(Brush.verticalGradient(if (Ui.dark) listOf(Color(0xF2171A23), Color(0xF20D0F15)) else listOf(Color(0xFAFFFFFF), Color(0xFAF1F2FD))))
                .border(1.dp, GlassBorder, shape).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** "7.5" for a valid 0–10 rating, null when missing or zero (no badge then). */
fun ratingBadge(c: Channel): String? {
    val v = c.rating?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: return null
    if (v <= 0.0 || v > 10.0) return null
    return "%.1f".format(java.util.Locale.US, v)
}


/**
 * Holding OK / Enter on a TV remote. Compose's long click only covers touch and mouse, so on a remote the held key (which the
 * system repeats) is turned into the long action once, and the release that follows is swallowed so it does not also click.
 */
fun Modifier.remoteLongPress(onLong: (() -> Unit)?): Modifier {
    if (onLong == null) return this
    return composed {
        var fired by remember { mutableStateOf(false) }
        onPreviewKeyEvent { e ->
            val k = e.nativeKeyEvent.keyCode
            if (k != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k != android.view.KeyEvent.KEYCODE_ENTER && k != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
            when (e.type) {
                androidx.compose.ui.input.key.KeyEventType.KeyDown -> when {
                    fired -> true
                    e.nativeKeyEvent.repeatCount > 0 -> { fired = true; onLong(); true }
                    else -> false
                }
                androidx.compose.ui.input.key.KeyEventType.KeyUp -> if (fired) { fired = false; true } else false
                else -> false
            }
        }
    }
}


/**
 * For a menu opened by holding OK: the key is still down when the menu appears, and its repeats and its release would activate
 * the first button. Until the key is released (or pressed again fresh) OK / Enter events are swallowed.
 */
fun Modifier.ignoreHeldOk(): Modifier = composed {
    var armed by remember { mutableStateOf(false) }
    onPreviewKeyEvent { e ->
        val k = e.nativeKeyEvent.keyCode
        if (armed || (k != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k != android.view.KeyEvent.KEYCODE_ENTER && k != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)) return@onPreviewKeyEvent false
        when {
            e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp -> { armed = true; true }
            e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { armed = true; false }
            else -> true
        }
    }
}


/**
 * Remote colour buttons on the focused card: red = favourite, green = watch later (movies / series), yellow = hide,
 * blue = details (movies / series). Each one answers with a short message so the press is never silent.
 */
fun Modifier.colorKeys(vm: AppViewModel, ch: Channel): Modifier = onPreviewKeyEvent { e ->
    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent false
    val vod = kindOf(ch) != Kind.Live
    when (e.nativeKeyEvent.keyCode) {
        android.view.KeyEvent.KEYCODE_PROG_RED -> {
            val had = ch.url in vm.favs
            vm.toggleFav(ch); vm.say(vm.tx(if (had) R.string.fav_removed_msg else R.string.fav_added_msg)); true
        }
        android.view.KeyEvent.KEYCODE_PROG_GREEN -> if (vod) { vm.toggleLater(ch); true } else false
        android.view.KeyEvent.KEYCODE_PROG_YELLOW -> { vm.hideChannel(ch); true }
        android.view.KeyEvent.KEYCODE_PROG_BLUE -> if (vod) { vm.openDetail(ch); true } else false
        else -> false
    }
}

/**
 * Message for an empty screen, with the action(s) that get the viewer out of it.
 * The first action takes the remote's focus, so a TV user can act with a single OK press.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun EmptyState(message: String, vararg actions: Pair<String, () -> Unit>) {
    val first = remember { FocusRequester() }
    val tv = LocalDevice.current.tv
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            message, color = TextSecondary, fontSize = 16.sp, lineHeight = 22.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp)
        )
        if (actions.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                actions.forEachIndexed { i, (label, act) ->
                    MBtn(label, filled = i == 0, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier, onClick = act)
                }
            }
            LaunchedEffect(Unit) { if (tv) runCatching { first.requestFocus() } }
        }
    }
}
