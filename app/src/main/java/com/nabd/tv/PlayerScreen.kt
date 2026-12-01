@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.ExperimentalTvMaterial3Api

/** Marker for "buffering / loading": drives the spinner, is never shown as text. */
const val STATUS_LOADING = "\u0000loading"

/**
 * Professional player screen.
 *
 * The video surface is never recomposed: all changing values live in [PlayerUiState].
 * Playback logic stays in [buildPlayer] / Media3; this file orchestrates UI, gestures,
 * TV keys, resume, A–B, sleep, external subtitles and all existing live-TV features.
 */

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val ch = vm.current ?: return
    val store = vm.store
    val live = vm.playMode == PlayMode.Live
    val vod = vm.playMode == PlayMode.Vod
    val dev = LocalDevice.current

    val ui = remember { PlayerUiState() }
    val feedback = remember { GestureFeedback() }
    val act = remember(ctx) { ctx.findActivity() }
    val am = remember(ctx) { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val vprefs = remember(ctx) { ctx.getSharedPreferences("player_view", Context.MODE_PRIVATE) }
    val thumbnails = rememberThumbnailLoader(ch.url)
    val chRef = rememberUpdatedState(ch)
    val chUrlState = rememberUpdatedState(ch.url)
    val rt = remember { PlayerRuntime() }

    val seriesKey = if (vod && kindOf(ch) == Kind.Series) vm.detail?.url else null
    val introEnd = seriesKey?.let { store.introEnd(it) } ?: 0L
    // Automatic windows (AniSkip for anime, TheIntroDB for movies / other series): intro, recap and credits.
    // A manually saved intro end still wins over them.
    val skipSegsState = remember(ch.url) { mutableStateOf<List<AniIntro>>(emptyList()) }
    val skipSegs = skipSegsState.value
    val manualSkip = introEnd > 0 && ui.position < introEnd - 1_500L && vod
    val autoSeg: AniIntro? = if (manualSkip || !vod) null else skipSegs.firstOrNull { sg ->
        ui.position >= sg.startMs - 2_000L &&
            if (sg.endMs < 0) ui.duration > 0 && ui.position < ui.duration - 3_000L else ui.position < sg.endMs - 1_500L
    }
    val showSkip = manualSkip || autoSeg != null
    // Credits that run to the end jump to the very end, so the normal next-episode / end card flow starts.
    val skipTarget: Long = when {
        manualSkip -> introEnd
        autoSeg == null -> 0L
        autoSeg.endMs < 0 -> maxOf(ui.duration - 500L, 0L)
        ui.duration > 0 -> minOf(autoSeg.endMs, ui.duration - 500L)
        else -> autoSeg.endMs
    }
    val skipLabel = when (autoSeg?.kind) {
        SkipKind.Recap -> R.string.skip_recap
        SkipKind.Credits -> R.string.skip_credits
        else -> R.string.a_0b73fbca
    }
    val rKey = "ratio2:" + (seriesKey ?: ch.url).hashCode()

    // Changing the decoder / buffer profile rebuilds the engine; playback position is carried over.
    val player = remember(rt.epoch, live) { buildPlayer(ctx, store, live) }
    val seriesRef = rememberUpdatedState(seriesKey)

    val core = PlayerCore(
        vm, ctx, ch, store, live, vod, dev, ui, feedback, act, am, vprefs, thumbnails, chRef, chUrlState, seriesRef,
        seriesKey, introEnd, rKey, player, rt, skipSegsState, autoSeg, manualSkip, showSkip, skipTarget, skipLabel
    )

    val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val copied = SubtitleFiles.copy(ctx, uri, chRef.value.url)
        if (copied == null) vm.say(S(R.string.a_6972e282)) else core.applyExternalSubtitle(copied)
    }
    core.actions = remember(player, rKey, seriesKey, subPicker) { core.buildActions(subPicker) }

    core.InitialEffects()
    core.EngineEffects()
    core.SessionEffects()

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rt.rootFocus)
            .focusable()
            .onPreviewKeyEvent { core.handleRemoteKey(it) }
    ) {
        core.VideoLayer()

        with(core) {
        // External subtitles are drawn by our own renderer, below the controls.
        key(ui.settingsRev) { ExternalSubtitleOverlay(ui, store, Modifier.fillMaxSize()) }

        PlayerStatusLayers(ui, vm, actions, feedback, showSkip, skipLabel) { doSkip() }

        PlayerControlLayers(ui, store, vm, actions, player, chRef, live, vod, dev, seriesKey, am, thumbnails,
            timelineFocus, playFocus, popupState, popupSubState) { openSheet(it) }

        if (ui.panel && live && !vm.inPip) {
            ChannelPanel(vm, chRef.value, { ui.panel = false; runCatching { rootFocus.requestFocus() } }, Modifier.align(Alignment.CenterStart))
        }

        PlayerEndLayers(ui, store, vm, actions, player, chRef, nextFocus, endFocus)
        PlayerSheetHost(ui, store, vm, actions, player, chRef, live, introEnd, seriesKey, rootFocus)
        }
    }
}
