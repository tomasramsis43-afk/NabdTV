package com.nabd.tv

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text

fun visibleTabs(vm: AppViewModel): List<Tab> = Tab.entries.filter { (it != Tab.Movies && it != Tab.Series) || vm.hasXtream }

/** Sections that live behind "More" in the top bar, so the bar holds only the five everyday ones. */
val MoreTabs = setOf(Tab.Recordings, Tab.Downloads)

/** The "More" menu: recordings, downloads and reloading the lists. */
fun openMoreMenu(vm: AppViewModel) {
    vm.menu = MenuRequest(vm.tx(R.string.nav_more), listOf(
        vm.tx(R.string.tab_recordings) to { vm.selectTab(Tab.Recordings) },
        vm.tx(R.string.tab_downloads) to { vm.selectTab(Tab.Downloads) },
        vm.tx(R.string.nav_reload) to { vm.refresh() }
    ))
}

/**
 * The whole main navigation is one horizontal app bar: brand, section names, search and account actions.
 * Sections are plain text with a soft focus wash and an animated underline for the selected one —
 * no rails, no boxes around each item.
 *
 * [onArt] = the bar floats over full-bleed artwork: no background box, only a soft dark fade for legibility,
 * and white labels so it reads on bright and dark images alike.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AppBar(vm: AppViewModel, d: Device, onArt: Boolean = false) {
    var searchOpen by remember { mutableStateOf(false) }
    val wide = d.widthDp >= 780
    val tabs = visibleTabs(vm)
    val reqs = remember { Tab.entries.associateWith { FocusRequester() } }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) { vm.query = said; searchOpen = true }
    }
    fun startVoice() {
        runCatching {
            voice.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Lang.code)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, vm.tx(R.string.voice_prompt))
            )
        }.onFailure { vm.say(vm.tx(R.string.voice_unsupported)) }
    }

    val edge = edgePad(d)
    Column(
        Modifier.fillMaxWidth()
            .then(
                if (onArt) Modifier.background(Brush.verticalGradient(listOf(Scrim.copy(alpha = 0.78f), Scrim.copy(alpha = 0.34f), Color.Transparent)))
                else Modifier
            )
            .padding(start = edge.start, end = edge.end, top = if (d.tv) 10.dp else 8.dp, bottom = if (d.tv) 8.dp else 6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = d.control),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 8.dp)
        ) {
            BrandMark(d, compact = !wide, onArt = onArt)
            if (wide) {
                SectionBar(vm, d, tabs, reqs, onArt, Modifier.weight(1f))
                SearchField(vm.query, { vm.query = it })
                IconBtn(Ic.Mic, { startVoice() })
            } else {
                Spacer(Modifier.weight(1f))
                IconBtn(Ic.Mic, { startVoice() }, size = 40.dp)
                IconBtn(if (searchOpen) Ic.Close else Ic.Search, { searchOpen = !searchOpen }, size = 40.dp)
            }
            if (vm.profileList.size > 1) {
                IconBtn(Ic.User, { vm.openProfiles() }, size = if (wide) null else 40.dp)
            }
            IconBtn(Ic.Settings, { vm.openSettings() }, size = if (wide) null else 40.dp)
        }
        if (!wide) {
            SectionBar(vm, d, tabs, reqs, onArt, Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        if (!wide && (searchOpen || vm.query.isNotEmpty())) {
            Spacer(Modifier.height(8.dp))
            SearchField(vm.query, { vm.query = it }, fillWidth = true)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BrandMark(d: Device, compact: Boolean, onArt: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(R.drawable.logo_mark), contentDescription = null,
            modifier = Modifier.size(if (d.tv) 36.dp else 32.dp).clip(RoundedCornerShape(10.dp))
        )
        if (!compact || d.tv) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Trova", fontSize = if (d.tv) 20.sp else 18.sp, fontWeight = FontWeight.Bold, color = if (onArt) Color.White else Ink)
            }
        }
    }
}

/**
 * Horizontal section names. Scrolling on narrow screens; the focused item gets a faint rounded wash,
 * the selected one an accent underline that animates in. D-pad focus is grouped so the bar behaves
 * like a single row and Down leaves it straight into the content.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun SectionBar(
    vm: AppViewModel,
    d: Device,
    tabs: List<Tab>,
    reqs: Map<Tab, FocusRequester>,
    onArt: Boolean,
    modifier: Modifier = Modifier
) {
    val shown = tabs.filter { it !in MoreTabs }
    val hasMore = tabs.any { it in MoreTabs }
    val moreReq = remember { FocusRequester() }
    androidx.compose.foundation.lazy.LazyRow(
        modifier = modifier
            .focusProperties {
                enter = { if (vm.tab in MoreTabs) moreReq else reqs[vm.tab] ?: FocusRequester.Default }
                exit = { dir ->
                    if (dir == FocusDirection.Down) vm.contentEntry() ?: FocusRequester.Default
                    else FocusRequester.Default
                }
            }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(if (d.tv) 4.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(shown.size) { i ->
            val t = shown[i]
            SectionItem(
                label = tr(t.labelRes),
                selected = vm.tab == t,
                tv = d.tv,
                onArt = onArt,
                focusRequester = reqs.getValue(t),
                onClick = { vm.selectTab(t) }
            )
        }
        if (hasMore) item {
            SectionItem(
                label = if (vm.tab in MoreTabs) tr(vm.tab.labelRes) + " ⋯" else tr(R.string.nav_more) + " ⋯",
                selected = vm.tab in MoreTabs,
                tv = d.tv,
                onArt = onArt,
                focusRequester = moreReq,
                onClick = { openMoreMenu(vm) }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SectionItem(
    label: String,
    selected: Boolean,
    tv: Boolean,
    onArt: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val zoom by animateFloatAsState(if (focused) 1.07f else 1f, tween(160), label = "tabZoom")
    val underline by animateDpAsState(if (selected) 22.dp else 0.dp, tween(220), label = "tabLine")
    Column(
        Modifier
            .scale(zoom)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    focused && tv -> Ink                                   // TV: unmistakable light pill under the remote
                    focused -> if (onArt) Color(0x33FFFFFF) else Accent.copy(alpha = 0.10f)
                    selected -> Accent.copy(alpha = 0.16f)
                    else -> Color.Transparent
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (tv) 15.dp else 11.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label,
            fontSize = if (tv) 15.sp else 13.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused && tv -> Bg
                onArt && (selected || focused) -> Color.White
                onArt -> Color(0xCCFFFFFF)
                selected -> Ink
                focused -> Ink
                else -> TextSecondary
            },
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.width(underline).height(3.dp).clip(CircleShape)
                .background(if (selected) Accent else Accent.copy(alpha = 0.55f))
        )
    }
}
