@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * State that must survive recomposition of [PlayerScreen]: created once with `remember`.
 * (These used to be `var x by remember { mutableStateOf(..) }` locals inside the one big composable.)
 */
internal class PlayerRuntime {
    var epoch by mutableIntStateOf(0)
    var pendingAt by mutableLongStateOf(-1L)
    var pendingPlay by mutableStateOf(true)
    var pendingResume by mutableLongStateOf(-1L)
    var view by mutableStateOf<PlayerView?>(null)
    var retries by mutableIntStateOf(0)
    var behindWindowRetries by mutableIntStateOf(0)
    var altUsed by mutableStateOf(false)
    var failoverPos by mutableLongStateOf(-1L)
    var failoverStamp by mutableLongStateOf(0L)
    var everReady by mutableStateOf(false)
    /** Live auto-reconnects in a row (reset once the channel has played for a while) and when it last became ready. */
    var liveReconnects by mutableIntStateOf(0)
    var readySince by mutableLongStateOf(0L)
    val stallHandler = android.os.Handler(android.os.Looper.getMainLooper())
    val stallRef = arrayOfNulls<Runnable>(1)
    var volAcc by mutableFloatStateOf(0f)
    var notedFor by mutableStateOf("")
    var startedAt by mutableLongStateOf(0L)
    val rootFocus = FocusRequester()
    val playFocus = FocusRequester()
    val timelineFocus = FocusRequester()
    val nextFocus = FocusRequester()
    val endFocus = FocusRequester()
    val popupState = mutableStateOf<PopupKind?>(null)
    val popupSubState = mutableStateOf<String?>(null)
    val prefApplied = arrayOf("", "")   // media url the saved audio / subtitle choice was applied to
}

/**
 * Everything the player screen's sections share. It is rebuilt on every composition of [PlayerScreen] (it is only a bag of
 * references plus the small helper functions that used to be local functions), so effects that capture it see exactly the
 * values (player, channel, ...) of the composition that started them. Mutable state lives in [PlayerUiState] and [PlayerRuntime].
 * The sections are extension functions on this class: PlayerEffects.kt, PlayerRemote.kt, PlayerVideoLayer.kt, PlayerActionsBuild.kt.
 */
internal class PlayerCore(
    val vm: AppViewModel,
    val ctx: Context,
    val ch: Channel,
    val store: Store,
    val live: Boolean,
    val vod: Boolean,
    val dev: Device,
    val ui: PlayerUiState,
    val feedback: GestureFeedback,
    val act: Activity?,
    val am: AudioManager,
    val vprefs: SharedPreferences,
    val thumbnails: ThumbnailLoader?,
    val chRef: State<Channel>,
    val chUrlState: State<String>,
    val seriesRef: State<String?>,
    val seriesKey: String?,
    val introEnd: Long,
    val rKey: String,
    val player: ExoPlayer,
    val rt: PlayerRuntime,
    val skipSegsState: MutableState<List<AniIntro>>,
    val autoSeg: AniIntro?,
    val manualSkip: Boolean,
    val showSkip: Boolean,
    val skipTarget: Long,
    val skipLabel: Int
) {
    lateinit var actions: PlayerActions

    val chUrl: String get() = chUrlState.value
    var skipSegs: List<AniIntro> by skipSegsState

    var epoch by rt::epoch
    var pendingAt by rt::pendingAt
    var pendingPlay by rt::pendingPlay
    var pendingResume by rt::pendingResume
    var view by rt::view
    var retries by rt::retries
    var behindWindowRetries by rt::behindWindowRetries
    var altUsed by rt::altUsed
    var failoverPos by rt::failoverPos
    var failoverStamp by rt::failoverStamp
    var everReady by rt::everReady
    var liveReconnects by rt::liveReconnects
    var readySince by rt::readySince
    var volAcc by rt::volAcc
    var notedFor by rt::notedFor
    var startedAt by rt::startedAt
    val stallHandler = rt.stallHandler
    val stallRef = rt.stallRef
    val prefApplied = rt.prefApplied
    val rootFocus = rt.rootFocus
    val playFocus = rt.playFocus
    val timelineFocus = rt.timelineFocus
    val nextFocus = rt.nextFocus
    val endFocus = rt.endFocus
    val popupState = rt.popupState
    val popupSubState = rt.popupSubState
    var popup by popupState
    var popupSub by popupSubState

    fun openSheet(tab: PlayerTab) {
        ui.sheet = tab
        ui.sheetRev++
        ui.overlay = true
        ui.ping++
    }

    fun hud(text: String) {
        ui.hudText = text
        ui.ping++
    }

    /** Shows the seconds just skipped ("+30" / "-30"), summed over rapid presses; direction change restarts the sum. */
    fun showSeekHud(deltaMs: Long) {
        val sec = (deltaMs / 1000L).toInt()
        if (sec == 0) return
        if (ui.seekHud.isEmpty() || (sec > 0) != (ui.seekHudAcc > 0)) ui.seekHudAcc = 0
        ui.seekHudAcc += sec
        ui.seekHudForward = ui.seekHudAcc > 0
        ui.seekHud = if (ui.seekHudAcc > 0) "+${ui.seekHudAcc}" else "${ui.seekHudAcc}"
        ui.seekHudRev++
    }

    /** Jumps over the window the skip button is showing (manual intro end, or an automatic intro / recap / credits window). */
    fun doSkip() {
        if (skipTarget <= 0L) return
        player.seekTo(skipTarget)
        ui.position = skipTarget
        hud(
            S(
                when {
                    manualSkip -> R.string.a_53d04dc8
                    autoSeg?.kind == SkipKind.Recap -> R.string.skipped_recap
                    autoSeg?.kind == SkipKind.Credits -> R.string.skipped_credits
                    else -> R.string.a_53d04dc8
                }
            )
        )
    }

    fun applyBrightness(value: Float) {
        ui.brightness = value.coerceIn(0.02f, 1f)
        act?.window?.let { w ->
            val lp = w.attributes
            lp.screenBrightness = ui.brightness
            w.attributes = lp
        }
    }

    fun applyVolumeDelta(delta: Float) {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        volAcc += delta * max * 1.3f
        val steps = volAcc.toInt()
        if (steps != 0) {
            val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (current + steps).coerceIn(0, max), 0)
            volAcc -= steps
        }
        ui.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        ui.volumeMax = max
    }

    fun clearSubtitleFile() {
        store.clearExternalSubtitle(chRef.value.url)
        ui.extSub = null
        ui.extCues = emptyList()
        ui.extCharset = ""
        ui.extError = null
        ui.activeCue = null
        if (store.subEnabled) player.setSubtitlesEnabled(true)
        ui.settingsRev++
    }

    fun applyExternalSubtitle(copied: ExternalSubtitle) {
        val res = SubtitleFiles.load(copied)
        store.setExternalSubtitle(chRef.value.url, copied)
        store.subEncoding = "auto"
        ui.extSub = copied
        ui.extCues = res.cues
        ui.extCharset = res.charset
        ui.extError = res.error
        ui.subOn = true
        store.subEnabled = true
        player.setSubtitlesEnabled(false)   // avoid double subtitles with Media3's renderer
        ui.settingsRev++
        vm.say(
            if (res.cues.isEmpty()) res.error ?: S(R.string.a_1122e8b1)
            else S(R.string.x_subs_loaded, res.cues.size)
        )
    }

    /** Re-applies the audio / subtitle language the user picked earlier for this series (once per episode). */
    fun applySeriesTrackPrefs() {
        val sk = seriesRef.value ?: return
        val url = chRef.value.url
        if (prefApplied[0] != url && ui.audioTracks.isNotEmpty()) {
            prefApplied[0] = url
            val al = store.seriesAudioLang(sk)
            if (al.isNotBlank()) ui.audioTracks.firstOrNull { sameLang(it.language, al) }
                ?.let { if (!it.selected) player.selectTrack(C.TRACK_TYPE_AUDIO, it) }
            if (store.seriesSubLang(sk) == "off" && ui.extSub == null) { player.setSubtitlesEnabled(false); ui.subOn = false }
        }
        if (prefApplied[1] != url && ui.textTracks.isNotEmpty()) {
            val sl = store.seriesSubLang(sk)
            if (sl.isNotBlank() && sl != "off" && ui.extSub == null) {
                prefApplied[1] = url
                ui.textTracks.firstOrNull { sameLang(it.language, sl) }?.let {
                    if (!it.selected) player.selectTrack(C.TRACK_TYPE_TEXT, it)
                    player.setSubtitlesEnabled(true); ui.subOn = true
                }
            }
        }
    }

    fun refreshTracks() {
        ui.audioTracks = player.audioTracks()
        ui.textTracks = player.textTracks()
        applySeriesTrackPrefs()
        ui.tracksRev++
        // Silent video: the file has audio but no track could be selected (codec the device cannot decode).
        val ag = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
        if (ag.isNotEmpty() && ag.none { it.isSelected }) {
            val f = runCatching { ag.first().getTrackFormat(0) }.getOrNull()
            hud(S(R.string.a_ff88db6d) + (f?.sampleMimeType?.substringAfter('/') ?: f?.codecs ?: "?") + "))")
        }
    }
}

/** True when two language codes are the same language (handles "ar" vs "ara", "en" vs "eng"). */
internal fun sameLang(a: String, b: String): Boolean {
    if (a.isBlank() || b.isBlank()) return false
    fun n(x: String) = runCatching { java.util.Locale(x.substringBefore('-').lowercase()).isO3Language }.getOrDefault(x.lowercase())
    return n(a) == n(b)
}
