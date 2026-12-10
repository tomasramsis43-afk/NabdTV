@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.math.roundToInt

/** The table of player actions (what every button, gesture and key calls). Built once per player / title. */
internal fun PlayerCore.buildActions(subPicker: ActivityResultLauncher<Array<String>>): PlayerActions {
    // Rebuilds the engine at the same position (decoder change, or an audio processor that the current sink lacks).
    val recreate: () -> Unit = {
        pendingAt = player.currentPosition
        pendingPlay = player.playWhenReady
        runCatching {
            player.playWhenReady = false
            player.stop()
        }
        ui.status = S(R.string.a_f0a1bbc7)
        epoch++
        ui.ping++
    }
    return PlayerActions(
            togglePlay = { player.playWhenReady = !player.playWhenReady; ui.ping++ },
            play = { player.playWhenReady = true; ui.ping++ },
            pause = { player.playWhenReady = false; ui.ping++ },
            stopPlayback = { vm.stop() },
            seekBy = { delta ->
                val max = if (player.duration > 0) player.duration - 500L else Long.MAX_VALUE
                val t = (player.currentPosition + delta).coerceIn(0L, maxOf(0L, max))
                player.seekTo(t)
                ui.position = t
                ui.ping++   // no centre-screen time text; the timeline shows the position
            },
            seekTo = { t -> player.seekTo(t); ui.position = t; ui.ping++ },
            restart = {
                player.seekTo(0L)
                ui.position = 0L
                ui.ended = false
                if (player.playbackState == Player.STATE_ENDED) player.prepare()
                player.playWhenReady = true
                ui.ping++
            },
            jumpTo = { t ->
                val max = if (player.duration > 0) player.duration - 500L else Long.MAX_VALUE
                val target = t.coerceIn(0L, maxOf(0L, max))
                player.seekTo(target); ui.position = target; ui.ping++
            },
            nextVideo = { vm.playNeighbor(1) },
            prevVideo = { vm.playNeighbor(-1) },
            nextEpisode = { if (vm.hasNextEpisode(chRef.value)) { vm.playNext(); ui.nextEp = null } },
            prevEpisode = { if (vm.hasPreviousEpisode(chRef.value)) vm.playPrevious() },
            setSpeed = { v ->
                player.setPlaybackSpeed(v); ui.speed = v; store.defaultSpeed = v; ui.settingsRev++
                hud("⏱ ${v}x")
            },
            setAspect = { mode ->
                ui.aspect = mode
                vprefs.edit().putString(rKey, mode.name).apply()
                ui.zoom = 1f; ui.panX = 0f; ui.panY = 0f
                hud("⛶ ${mode.label}")
            },
            zoomBy = { delta ->
                val z = (ui.zoom + delta).coerceIn(1f, 4f)
                ui.zoom = z
                if (z <= 1.001f) { ui.panX = 0f; ui.panY = 0f }
                hud("🔍 ${(z * 100).roundToInt()}%")
            },
            resetZoom = { ui.zoom = 1f; ui.panX = 0f; ui.panY = 0f; hud("🔍 100%") },
            rotate = { ui.rotation = (ui.rotation + 90) % 360; hud("↻ ${ui.rotation}°") },
            resetTransform = { ui.zoom = 1f; ui.panX = 0f; ui.panY = 0f; ui.rotation = 0; hud("↺") },
            setLoop = { on -> ui.loop = on; ui.settingsRev++; hud(if (on) S(R.string.a_4fcdcb8e) else S(R.string.a_33dc780a)) },
            setPointA = {
                ui.abStart = player.currentPosition
                if (ui.abEnd <= ui.abStart) ui.abEnd = -1L
                hud("A · ${fmtTime(ui.abStart)}")
            },
            setPointB = {
                if (ui.abStart < 0) vm.say(S(R.string.a_da7f36ee))
                else if (player.currentPosition <= ui.abStart) vm.say(S(R.string.a_5bce9aef))
                else { ui.abEnd = player.currentPosition; hud("B · ${fmtTime(ui.abEnd)}") }
            },
            clearAb = { ui.abStart = -1L; ui.abEnd = -1L; hud(S(R.string.a_3acb3f5d)) },
            setSleep = { minutes ->
                if (minutes <= 0) { vm.sleepAt = 0L; ui.sleepEnd = false; vm.say(S(R.string.a_c125a5f3)) }
                else {
                    vm.sleepAt = System.currentTimeMillis() + minutes * 60_000L
                    ui.sleepEnd = false
                    vm.say(S(R.string.x_sleep_after, minutes))
                }
                ui.settingsRev++
            },
            setSleepEnd = { ui.sleepEnd = true; vm.sleepAt = 0L; vm.say(S(R.string.a_3771c6cb)); ui.settingsRev++ },
            cancelSleep = { ui.sleepEnd = false; vm.sleepAt = 0L; vm.say(S(R.string.a_c125a5f3)); ui.settingsRev++ },
            toggleLock = {
                ui.locked = !ui.locked
                ui.overlay = !ui.locked
                ui.lockHint = ui.locked
                ui.ping++
            },
            enterPip = {
                val ok = (act as? MainActivity)?.enterPip() == true
                if (!ok) vm.say(S(R.string.a_31203a04))
            },
            hideControls = { ui.overlay = false },
            openChannels = { if (live) { ui.panel = true; ui.ping++ } else vm.say(S(R.string.a_115f09a4)) },
            loadSubtitle = { subPicker.launch(arrayOf("*/*")) },
            removeSubtitle = { clearSubtitleFile(); vm.say(S(R.string.a_0b2e99bd)) },
            selectSubtitle = { index ->
                val track = ui.textTracks.getOrNull(index) ?: return@PlayerActions
                if (ui.extSub != null) clearSubtitleFile()
                player.selectTrack(C.TRACK_TYPE_TEXT, track)
                ui.subOn = true
                store.subEnabled = true
                player.setSubtitlesEnabled(true)
                seriesKey?.let { store.setSeriesSubLang(it, track.language) }   // remembered for the next episodes
                ui.settingsRev++
            },
            setSubtitleEncoding = { enc ->
                store.subEncoding = enc
                ui.extSub?.let { sub ->
                    val updated = sub.copy(encoding = enc)
                    val res = SubtitleFiles.reDecode(sub, enc)
                    store.setExternalSubtitle(chRef.value.url, updated)
                    ui.extSub = updated
                    ui.extCues = res.cues
                    ui.extCharset = res.charset
                    ui.extError = res.error
                }
                ui.settingsRev++
                vm.say(if (enc == "auto") S(R.string.a_6316a65b) else S(R.string.x_enc_changed, enc))
            },
            setSubtitleDelay = { ms ->
                store.subDelayMs = ms.coerceIn(-10_000, 10_000)
                ui.settingsRev++
                hud("💬 ${store.subDelayMs} ms")
            },
            setSubtitlesEnabled = { on ->
                ui.subOn = on
                store.subEnabled = on
                seriesKey?.let { k -> if (!on) store.setSeriesSubLang(k, "off") else if (store.seriesSubLang(k) == "off") store.setSeriesSubLang(k, "") }
                if (on && ui.extSub == null) player.setSubtitlesEnabled(true)
                else if (!on) player.setSubtitlesEnabled(false)
                ui.settingsRev++
            },
            setAudioTrack = { track ->
                player.selectTrack(C.TRACK_TYPE_AUDIO, track); ui.tracksRev++
                val saved = seriesKey != null && track.language.isNotBlank()
                if (saved) seriesKey?.let { store.setSeriesAudioLang(it, track.language) }   // remembered for the next episodes
                hud("🔊 ${track.label}" + if (saved) S(R.string.a_53712cf7) else "")
            },
            clearAudioOverride = {
                player.clearTrackOverride(C.TRACK_TYPE_AUDIO)
                seriesKey?.let { store.setSeriesAudioLang(it, "") }
                hud(S(R.string.a_410e1499))
            },
            setAudioDelay = { ms ->
                store.audioDelayMs = ms.coerceIn(-2_000, 2_000)
                AudioDelayBus.ms = store.audioDelayMs
                ui.settingsRev++
                hud("🔊 ${store.audioDelayMs} ms")
                // Same as night mode: a delay set while the sink has no PCM chain would otherwise wait for the next start.
                if (store.audioDelayMs != 0 && !player.hasPcmChain()) recreate()
            },
            adjustBrightness = { delta ->
                applyBrightness(ui.brightness + delta)
                feedback.kind = GestureKind.Brightness
                feedback.progress = ui.brightness
                feedback.active = true
            },
            resetBrightness = {
                val current = act?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                applyBrightness(current)
                feedback.kind = GestureKind.Brightness; feedback.progress = ui.brightness; feedback.active = true
            },
            setVolumePercent = { percent ->
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (percent * max).roundToInt().coerceIn(0, max), 0)
                ui.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                feedback.kind = GestureKind.Volume
                feedback.progress = percent.coerceIn(0f, 1f)
                feedback.active = true
            },
            adjustVolume = { up ->
                am.stepVolume(up)
                ui.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                ui.volumeMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                feedback.kind = GestureKind.Volume
                feedback.progress = ui.volume.toFloat() / ui.volumeMax.coerceAtLeast(1)
                feedback.active = true
                hud("🔊 ${ui.volume}/${ui.volumeMax}")
            },
            toggleMute = {
                if (am.isStreamMute(AudioManager.STREAM_MUSIC))
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                else
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                hud(if (am.isStreamMute(AudioManager.STREAM_MUSIC)) "🔇" else "🔊")
            },
            toggleAudioBoost = { store.audioBoost = !store.audioBoost; ui.settingsRev++; hud(if (store.audioBoost) "🔊 +8 dB" else "🔊") },
            toggleNightAudio = {
                store.nightAudio = !store.nightAudio
                NightAudioBus.on = store.nightAudio
                ui.settingsRev++
                hud(if (store.nightAudio) "🌙 " + S(R.string.night_audio) else "🔊 " + S(R.string.night_audio_off))
                // The processor is only in the audio sink when it was needed at start-up: add it now by rebuilding the engine.
                if (store.nightAudio && !player.hasPcmChain()) recreate()
            },
            recreatePlayer = recreate,
            retry = {
                retries = 0; altUsed = false
                ui.error = null; ui.errorDetail = ""; ui.status = STATUS_LOADING
                player.prepare(); player.playWhenReady = true
                ui.ping++
            },
            openExternal = {
                runCatching {
                    val i = Intent().setDataAndType(Uri.parse(chRef.value.url), "video/*").setAction(Intent.ACTION_VIEW)
                    ctx.startActivity(Intent.createChooser(i, S(R.string.a_a332848d)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { vm.say(S(R.string.a_34286b07)) }
            },
            interact = { ui.overlay = true; ui.ping++ },
            changed = { ui.settingsRev++ },
            useSubtitle = { applyExternalSubtitle(it) }
        )
}
