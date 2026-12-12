package com.nabd.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Live TV as a TV-guide list (UI vision, phase 2): number · logo · name · what is on now with its progress and times.
 * The focused row is a light pill, and a side panel shows the channel under the remote (now, next, description).
 */

private val hhmm = SimpleDateFormat("HH:mm", Locale.US)
private fun clock(t: Long): String = hhmm.format(Date(t))

/** Share of [p] already aired, 0..1. */
internal fun progShare(p: Prog, now: Long = System.currentTimeMillis()): Float =
    ((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)).coerceIn(0f, 1f)

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LiveRow(vm: AppViewModel, ch: Channel, onFocused: (Channel) -> Unit, modifier: Modifier = Modifier) {
    val d = LocalDevice.current
    val key = ch.url + ch.id
    val fr = rememberCardFocus(vm, key)
    val locked = vm.parental.needsPin(ch)
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val fg = if (focused) Bg else Ink
    val sub = if (focused) Bg.copy(alpha = 0.72f) else TextSecondary
    val (now, _) = vm.nowNext(ch)
    Row(
        modifier
            .fillMaxWidth()
            .focusRequester(fr)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) { vm.lastFocusKey = key; onFocused(ch) } }
            .clip(shape)
            .background(if (focused) Ink else Color.Transparent)
            .remoteLongPress { vm.channelMenu(ch) }
            .semantics(mergeDescendants = true) { contentDescription = ch.name }
            .combinedClickable(onClick = { vm.open(ch) }, onLongClick = { vm.channelMenu(ch) }, role = Role.Button)
            .padding(horizontal = 12.dp, vertical = if (d.tv) 8.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            if (ch.number > 0) "${ch.number}" else "", modifier = Modifier.width(38.dp),
            fontSize = 15.sp, fontWeight = FontWeight.Bold, color = sub, maxLines = 1
        )
        ChannelLogo(ch, Modifier.size(width = 62.dp, height = 40.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (if (ch.url in vm.favs) "★ " else "") + ch.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = fg,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(now?.title ?: " ", fontSize = 13.sp, color = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now != null) {
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(if (focused) Bg.copy(alpha = 0.18f) else Hairline)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progShare(now)).background(if (focused) Bg else Accent))
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (now != null) Text("${clock(now.start)} – ${clock(now.stop)}", fontSize = 12.sp, color = sub, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ch.hasCatchup) Text("↺", fontSize = 12.sp, color = if (focused) Bg else Accent)
                if (locked) Text("🔒", fontSize = 12.sp)
                HealthDot(vm.health.state(ch.url))
            }
        }
    }
}

@Composable
private fun ChannelLogo(ch: Channel, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(SurfHigh).padding(3.dp), contentAlignment = Alignment.Center) {
        val chain = rememberImageChain(remember(ch.logo) { listOfNotNull(ch.logo).filter { it.isNotBlank() } })
        val req = chain.request()
        if (!chain.exhausted && req != null) AsyncImage(
            model = req, contentDescription = null, contentScale = ContentScale.Fit,
            onError = { chain.fail() }, modifier = Modifier.fillMaxSize()
        ) else Text(ch.name.take(2), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
    }
}

/** The channel under the remote: logo, what is on now (with time left), what comes next, and Watch / favourite / from-start buttons. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun LiveInfoPane(vm: AppViewModel, ch: Channel?, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(Radius.card)).background(Surf).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (ch == null) return@Column
        val (now, next) = vm.nowNext(ch)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(SurfHigh), contentAlignment = Alignment.Center) {
            ChannelLogo(ch, Modifier.fillMaxWidth(0.6f).fillMaxHeight(0.6f))
            Text(
                "● " + tr(R.string.live_now_badge), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFFE5233A)).padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(ch.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (now != null) {
            val left = ((now.stop - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
            Text(tr(R.string.live_now_left, left), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Accent)
            Text(now.title, fontSize = 17.sp, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (now.desc.isNotBlank()) Text(now.desc, fontSize = 13.sp, color = TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        } else {
            Text(tr(R.string.live_no_guide), fontSize = 14.sp, color = TextSecondary)
        }
        if (next != null) Text(tr(R.string.live_next_at, clock(next.start), next.title), fontSize = 14.sp, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Actions for this channel: Left from the list reaches them (Right goes back).
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MBtn(tr(R.string.live_watch), icon = Ic.Play) { vm.open(ch) }
            val fav = ch.url in vm.favs
            MBtn(if (fav) "★" else "☆", filled = false, description = tr(if (fav) R.string.cap_fav_remove else R.string.cap_fav_add)) { vm.toggleFav(ch) }
            if (now != null && ch.hasCatchup) MBtn("↺", filled = false, description = tr(R.string.a_e2994e5b)) { vm.playCatchup(ch, now) }
        }
        Spacer(Modifier.weight(1f))
        Text(tr(R.string.live_keys_hint), fontSize = 12.sp, color = TextMuted)
    }
}
