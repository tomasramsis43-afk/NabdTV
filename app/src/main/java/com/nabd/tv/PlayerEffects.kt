@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.CaptionStyleCompat
import kotlinx.coroutines.delay

/** Initial values, per-title reset, skip windows, aspect / subtitle appearance and the remembered external subtitle. */
@Composable
internal fun PlayerCore.InitialEffects() {
    LaunchedEffect(ui.overlay) { if (!ui.overlay) { popup = null; popupSub = null } }

    // Closing a popup menu (picking an item, tapping outside it, or Back) removes its focused row from the composition,
    // which used to leave the remote with no focus at all, so the timeline could not be selected again. Hand the focus
    // back to the timeline (or the play button when there is none) once the popup is gone.
    var popupWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(popup) {
        if (popup != null) { popupWasOpen = true; return@LaunchedEffect }
        if (!popupWasOpen) return@LaunchedEffect
        popupWasOpen = false
        if (ui.overlay && ui.sheet == null && !ui.panel && !ui.locked && dev.tv) {
            runCatching { if ((vod || live) && ui.duration > 0) timelineFocus.focusWhenReady() else playFocus.focusWhenReady() }
        }
    }

    LaunchedEffect(Unit) {
        ui.volumeMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        ui.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        ui.brightness = act?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        rootFocus.requestFocus()
    }

    LaunchedEffect(ch.url) {
        ui.zoom = 1f; ui.panX = 0f; ui.panY = 0f; ui.rotation = 0
        ui.abStart = -1L; ui.abEnd = -1L
    }

    // Automatic windows. Anime episodes: AniSkip first; other series and movies: TheIntroDB (needs the TMDB key).
    // Silent on any failure, and a manually saved intro end still takes priority.
    LaunchedEffect(ch.url, seriesKey) {
        skipSegs = emptyList()
        if (!vod) return@LaunchedEffect
        val http = vm.repo.http
        if (seriesKey != null) {
            val ep = vm.episodes.firstOrNull { it.url == ch.url } ?: return@LaunchedEffect
            val name = vm.detail?.name ?: return@LaunchedEffect
            skipSegs = AniSkip.segments(http, ctx, name, ep.season, ep.num)
                .ifEmpty { TheIntroDb.segments(http, ctx, store.tmdbKey, name, true, ep.season, ep.num) }
        } else if (kindOf(ch) == Kind.Movie) {
            skipSegs = TheIntroDb.segments(http, ctx, store.tmdbKey, ch.name, false, null, null)
        }
    }

    LaunchedEffect(rKey) {
        val legacy = runCatching { vprefs.getInt("r:" + (seriesKey ?: ch.url).hashCode(), -1) }.getOrDefault(-1)
        val legacyMode = when (legacy) {
            0 -> AspectMode.Fit
            1 -> AspectMode.Fill
            2 -> AspectMode.Stretch
            3 -> AspectMode.Smart
            else -> null
        }
        val saved = runCatching { vprefs.getString(rKey, null) }.getOrNull()
        ui.aspect = saved?.let { AspectMode.of(it) } ?: legacyMode ?: AspectMode.of(store.defaultAspect)
        ui.loop = store.loopByDefault
        ui.seekInterval = store.seekInterval
        ui.subOn = store.subEnabled
    }

    LaunchedEffect(view, ui.settingsRev) {
        view?.subtitleView?.apply {
            setFractionalTextSize(store.subSize)
            setStyle(
                CaptionStyleCompat(
                    store.subColor,
                    if (store.subBackground) 0xAA000000.toInt() else Color.Transparent.value.toInt(),
                    0,
                    if (store.subOutline) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
                    0xFF000000.toInt(),
                    null
                )
            )
        }
    }

    // External subtitle remembered for this title.
    LaunchedEffect(ch.url, player) {
        ui.extSub = null; ui.extCues = emptyList(); ui.extCharset = ""; ui.extError = null; ui.activeCue = null
        val sub = store.externalSubtitle(ch.url)
        if (sub != null) {
            val res = SubtitleFiles.load(sub)
            if (res.error == null && res.cues.isNotEmpty()) {
                ui.extSub = sub
                ui.extCues = res.cues
                ui.extCharset = res.charset
                ui.extError = null
                if (store.subEnabled) player.setSubtitlesEnabled(false)
            } else {
                store.clearExternalSubtitle(ch.url)
            }
        } else if (store.subEnabled) {
            player.setSubtitlesEnabled(true)
        }
    }
}

/** Engine lifecycle: Media3 listener (errors, failover, retries, end of media), release, network return, loading a title, position mirror. */
@Composable
internal fun PlayerCore.EngineEffects() {
    DisposableEffect(player) {
        val retryHandler = android.os.Handler(android.os.Looper.getMainLooper())
        // Display-mode matching: from the format's frame rate, or measured from the shown frames when the stream has none.
        val applyAfr = { measured: Float? ->
            act?.let { a ->
                runCatching { matchDisplayRefreshRate(a, player, measured) }.getOrNull()?.let { hz ->
                    hud(S(R.string.afr_switched, String.format(java.util.Locale.US, "%.2f", hz).trimEnd('0').trimEnd('.')))
                }
            }
        }
        val fpsProbe = FpsProbe { fps -> if (store.afrMode == "switch") applyAfr(fps) }
        player.setVideoFrameMetadataListener(fpsProbe)
        /**
         * Live channels drop now and then (the provider closes the connection, a segment is missing, the server is busy for a
         * moment). Instead of ending on a message, reopen the channel at the live edge: at once, then after 3, 6 and 12 seconds.
         * The count starts again once the channel has played for 30 seconds. False when the attempts are used up.
         */
        fun reconnectLive(): Boolean {
            if (!live) return false
            val now = System.currentTimeMillis()
            if (readySince > 0L && now - readySince > 30_000L) liveReconnects = 0
            readySince = 0L
            if (liveReconnects >= LIVE_RECONNECT_WAITS.size) return false
            val wait = LIVE_RECONNECT_WAITS[liveReconnects]
            liveReconnects++
            ui.error = null
            ui.status = S(R.string.live_reconnecting)
            val forUrl = chUrl
            retryHandler.postDelayed({
                if (chUrl == forUrl) runCatching { player.seekToDefaultPosition(); player.prepare(); player.playWhenReady = true }
            }, wait)
            return true
        }

        /**
         * A live connection that has gone dead (the server stopped sending but did not close it) otherwise keeps the loading
         * circle up until the read timeout or the 15 s stall check. While a channel that already played is loading, watch the
         * buffer: when no data at all has arrived for [LIVE_DEAD_LINK_MS], reopen the channel at once.
         */
        val deadHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var onDeadLink: () -> Unit = {}
        var lastBuffered = -1L
        var lastMoveAt = 0L
        val deadWatch = object : Runnable {
            override fun run() {
                if (!live || player.playbackState != Player.STATE_BUFFERING || ui.error != null) return
                val b = player.bufferedPosition
                val now = android.os.SystemClock.elapsedRealtime()
                if (b != lastBuffered) { lastBuffered = b; lastMoveAt = now }
                else if (now - lastMoveAt >= LIVE_DEAD_LINK_MS) { onDeadLink(); return }
                deadHandler.postDelayed(this, 1_000L)
            }
        }
        fun armDeadWatch(state: Int) {
            deadHandler.removeCallbacks(deadWatch)
            if (live && everReady && state == Player.STATE_BUFFERING) {
                lastBuffered = player.bufferedPosition
                lastMoveAt = android.os.SystemClock.elapsedRealtime()
                deadHandler.postDelayed(deadWatch, 1_000L)
            }
        }

        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = refreshTracks()

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (store.afrMode == "switch") fpsProbe.arm() else fpsProbe.disarm()   // new stream: measure again
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (store.afrMode == "switch" && size.width > 0) {
                    if ((player.videoFormat?.frameRate ?: -1f) > 0f) { fpsProbe.disarm(); applyAfr(null) } else fpsProbe.arm()
                }
                ui.videoW = size.width
                ui.videoH = size.height
                ui.videoAr = if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 0f
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) { ui.playing = isPlaying }
            override fun onPlaybackParametersChanged(parameters: androidx.media3.common.PlaybackParameters) { ui.speed = parameters.speed }

            override fun onPlayerError(error: PlaybackException) {
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val url = chUrl
                val alternate = when {
                    url.endsWith(".ts") -> url.removeSuffix(".ts") + ".m3u8"
                    url.endsWith(".m3u8") -> url.removeSuffix(".m3u8") + ".ts"
                    else -> null
                }
                val stalled = error.message == "Stalled"                 // the link hung (no data for a long time): do not retry it, switch
                val hasAlt = vm.hasFailoverCandidate()
                when {
                    error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && behindWindowRetries < 3 -> {
                        // A live playlist can repeatedly expire. Recover a few times, then use the normal failover path.
                        behindWindowRetries++
                        player.seekToDefaultPosition(); player.prepare()
                    }
                    // With another source available one quick retry is enough; a stalled or repeatedly expired live window is not retried here.
                    !stalled && error.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && retries < (if (hasAlt) 1 else 2) && (code == null || code >= 500) -> {
                        retries++
                        // Retrying at once hammers a provider that is already refusing (503 / connection limit): back off.
                        val wait = if (code != null) (if (hasAlt) 1_000L else retries * 2_000L) else 0L
                        if (wait > 0) ui.status = S(R.string.a_1e15c4e2)
                        retryHandler.postDelayed({ runCatching { player.prepare() } }, wait)
                    }
                    !altUsed && alternate != null -> {
                        altUsed = true; retries = 0
                        player.setMediaItem(mediaItemFor(alternate)); player.prepare(); player.playWhenReady = true
                        ui.status = S(R.string.a_64ba4488)
                    }
                    else -> {
                        vm.health.markFailure(url)
                        // Continue the movie / episode from where it stopped on the other source instead of from the start.
                        if (!live && player.currentPosition > 5_000L) { failoverPos = player.currentPosition; failoverStamp = System.currentTimeMillis() }
                        val showError = {
                            failoverPos = -1L
                            ui.error = PlaybackErrors.message(PlaybackErrors.classify(code, error.errorCode))
                            ui.errorDetail = (code?.let { "HTTP $it" } ?: error.errorCodeName) +
                                (error.cause?.message?.let { " · $it" } ?: "")
                            ui.status = ""
                        }
                        // Live without another source: reconnect a few times (unless the provider refuses this link outright).
                        val transient = code == null || code >= 500 || code == 408 || code == 429
                        if (live && vm.failover()) ui.status = S(R.string.a_fb546072)
                        else if (live && transient && reconnectLive()) Unit
                        else if (!live && vm.tryVodFailover(showError)) ui.status = S(R.string.x_vod_failover)
                        else showError()
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                stallRef[0]?.let { stallHandler.removeCallbacks(it) }
                armDeadWatch(state)
                if (state == Player.STATE_BUFFERING) {
                    // A link that neither plays nor fails: after 20 s at the start (30 s once it has played) switch to another source.
                    // Live without another source: reopen the channel after 15 s instead of spinning for ever.
                    val r = Runnable {
                        if (player.playbackState != Player.STATE_BUFFERING || ui.error != null) return@Runnable
                        val stalled = PlaybackException("Stalled", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                        if (vm.hasFailoverCandidate()) onPlayerError(stalled)
                        else if (live && !reconnectLive()) onPlayerError(stalled)
                    }
                    stallRef[0] = r
                    stallHandler.postDelayed(r, if (live && !vm.hasFailoverCandidate()) 15_000L else if (everReady) 30_000L else 20_000L)
                }
                when (state) {
                    Player.STATE_BUFFERING -> ui.status = STATUS_LOADING
                    Player.STATE_READY -> {
                        everReady = true
                        if (readySince == 0L) readySince = System.currentTimeMillis()
                        ui.status = ""
                        retries = 0
                        if (pendingResume > 0) {
                            if (player.duration > pendingResume + 5_000L) {
                                player.playWhenReady = false
                                ui.resumeAt = pendingResume
                            } else player.playWhenReady = true   // nothing to ask about: start playing instead of staying paused
                            pendingResume = -1L
                        }
                        if (LiveRewind.pending > 0) {
                            val seconds = LiveRewind.pending
                            LiveRewind.pending = 0
                            if (player.isCurrentMediaItemSeekable) player.seekTo((player.currentPosition - seconds * 1000L).coerceAtLeast(0L))
                            else vm.say(S(R.string.a_8aa1f737))
                        }
                        if (live) {
                            vm.health.markSuccess(chUrl, System.currentTimeMillis() - startedAt)
                            refreshTracks()
                        }
                    }
                    Player.STATE_ENDED -> {
                        if (ui.loop && !live) {
                            player.seekTo(0L); player.playWhenReady = true
                        } else if (vod) {
                            vm.saveProgress(chRef.value, player.duration, player.duration)
                            if (ui.sleepEnd) {
                                ui.sleepEnd = false
                                vm.stop()
                            } else {
                                val next = vm.nextEpisodeOf(chRef.value)
                                if (next != null) {
                                    ui.nextEp = next
                                } else {
                                    ui.ended = true
                                }
                            }
                        } else if (live) {
                            // A live stream never really ends: the connection was closed. Reopen it at the live edge.
                            if (!reconnectLive()) ui.status = S(R.string.a_59bb3584)
                        }
                    }
                }
            }
        }
        onDeadLink = {
            val stalled = PlaybackException("Stalled", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            if (vm.hasFailoverCandidate()) listener.onPlayerError(stalled) else reconnectLive()
        }
        player.addListener(listener)
        onDispose {
            deadHandler.removeCallbacksAndMessages(null)
            retryHandler.removeCallbacksAndMessages(null); stallHandler.removeCallbacksAndMessages(null); player.removeListener(listener)
            fpsProbe.disarm(); runCatching { player.clearVideoFrameMetadataListener(fpsProbe) }
        }
    }

    // Each engine rebuild creates a new ExoPlayer; the old one must be released (audio focus, decoder, network).
    DisposableEffect(player) {
        onDispose {
            // Silence at once; the blocking release runs right after the next frame so leaving the player is not held up by the decoder / network.
            runCatching { player.playWhenReady = false; player.setVideoSurface(null) }
            android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { player.release() } }
        }
    }

    // The connection came back while playback is stopped by an error: try once more by itself instead of waiting for the viewer to press Retry.
    val netCtx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(player) {
        val cm = netCtx.getSystemService(android.net.ConnectivityManager::class.java)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { main.post { if (ui.error != null) actions.retry() } }
        }
        runCatching { cm?.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(cb) } }
    }

    LaunchedEffect(ch.url, player) {
        // Zapping: the banner shows the new channel at once, but the stream is only opened once the key presses stop.
        // Every press used to open (and drop) a connection, which providers with a connection limit answer with 503 / 429.
        if (live && notedFor.isNotEmpty() && notedFor != ch.url) {
            ui.zapBanner = true
            ui.status = STATUS_LOADING
            delay(350)
        }
        retries = 0; behindWindowRetries = 0; altUsed = false; everReady = false; liveReconnects = 0; readySince = 0L
        stallRef[0]?.let { stallHandler.removeCallbacks(it) }
        ui.error = null; ui.errorDetail = ""; ui.nextEp = null; ui.ended = false
        ui.hudText = ""; ui.resumeAt = -1L; ui.status = STATUS_LOADING
        pendingResume = -1L
        startedAt = System.currentTimeMillis()

        val mode = vm.playMode
        // Failover to another source of the same title: continue from where the failed one stopped.
        val foPos = if (mode == PlayMode.Vod && failoverPos > 5_000L && System.currentTimeMillis() - failoverStamp < 20_000L) failoverPos else -1L
        failoverPos = -1L
        val resume = when {
            foPos > 0L -> foPos
            pendingAt >= 0L -> pendingAt
            mode == PlayMode.Vod && store.rememberPosition &&
                ResumeMode.of(store.resumeMode) == ResumeMode.Always && vm.resumeAt > 5_000L -> vm.resumeAt
            else -> 0L
        }
        if (foPos < 0L && pendingAt < 0L && mode == PlayMode.Vod && store.rememberPosition &&
            ResumeMode.of(store.resumeMode) == ResumeMode.Ask && vm.resumeAt > 5_000L
        ) pendingResume = vm.resumeAt
        pendingAt = -1L

        player.setMediaItem(mediaItemFor(ch.url), if (resume > 0L) resume else C.TIME_UNSET)
        player.prepare()
        player.playWhenReady = pendingPlay && pendingResume <= 0L
        pendingPlay = true
        player.setPlaybackSpeed(if (live) 1f else store.defaultSpeed)
        ui.speed = player.playbackParameters.speed
        if (notedFor != ch.url) { vm.noteStart(ch); notedFor = ch.url }
        if (live) { delay(2_500); vm.prefetchNeighbors() }
    }

    // Position, cue, A–B and volume mirror. Runs independently of control visibility.
    LaunchedEffect(player) {
        while (true) {
            ui.position = player.currentPosition.coerceAtLeast(0L)
            ui.duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
            ui.buffered = player.bufferedPosition
            ui.playing = player.isPlaying
            ui.wantPlay = player.playWhenReady
            ui.speed = player.playbackParameters.speed
            ui.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            ui.volumeMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            ui.activeCue = if (ui.extCues.isNotEmpty() && ui.subOn && store.subEnabled)
                SubtitleParser.active(ui.extCues, ui.position, store.subDelayMs) else null
            if (ui.abStart >= 0 && ui.abEnd > ui.abStart && ui.position >= ui.abEnd) player.seekTo(ui.abStart)
            delay(200)
        }
    }

    LaunchedEffect(ui.sheet, ui.stats, player) {
        while (true) {
            if (ui.sheet == PlayerTab.Info || ui.stats) ui.infoText = playbackStats(player)
            delay(1_000)
        }
    }
}

/** Service, lifecycle, progress saving, orientation, HUD timers, focus hand-over, auto skip / next episode, timers and Back handling. */
@Composable
internal fun PlayerCore.SessionEffects() {
    LaunchedEffect(ch.url) { PlaybackService.start(ctx, ch.name) }

    DisposableEffect(Unit) {
        PlaybackBus.stop = { vm.stop() }
        onDispose {
            PlaybackBus.stop = null
            PlaybackService.stop(ctx)
            vm.health.flush()
            act?.window?.let { w -> val lp = w.attributes; lp.screenBrightness = -1f; w.attributes = lp }
            act?.let { runCatching { resetDisplayMode(it) } }
        }
    }

    // Stop sending video frames while the app is in the background (audio keeps playing).
    DisposableEffect(act, player) {
        val lc = (act as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP || event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                val disable = event == androidx.lifecycle.Lifecycle.Event.ON_STOP && !vm.inPip
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disable).build()
            }
        }
        lc?.addObserver(observer)
        onDispose { lc?.removeObserver(observer) }
    }

    // Save the position of the outgoing title before its media item is replaced.
    DisposableEffect(ch.url, player) {
        val outgoing = ch   // captured now: chRef already points at the next episode when this runs
        onDispose {
            if (store.rememberPosition && vm.playMode == PlayMode.Vod && ui.duration > 0 && ui.resumeAt <= 0L && ui.error == null)
                vm.saveProgress(outgoing, ui.position, ui.duration)
        }
    }

    LaunchedEffect(ch.url, player) {
        while (true) {
            delay(10_000)
            if (store.rememberPosition && vm.playMode == PlayMode.Vod && ui.duration > 0 && ui.resumeAt <= 0L && ui.error == null)
                vm.saveProgress(chRef.value, ui.position, ui.duration)
        }
    }

    DisposableEffect(store.audioBoost, player, ui.tracksRev) {
        val enhancer = if (store.audioBoost) runCatching {
            LoudnessEnhancer(player.audioSessionId).apply { setTargetGain(800); enabled = true }
        }.getOrNull() else null
        onDispose { runCatching { enhancer?.release() } }
    }

    val originalOrientation = remember(act) { act?.requestedOrientation }
    DisposableEffect(Unit) {
        onDispose {
            if (!dev.tv) act?.requestedOrientation = originalOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(ui.settingsRev, dev.tv) {
        if (!dev.tv && act != null) {
            act.requestedOrientation = when (OrientationPref.of(store.playerOrientation)) {
                OrientationPref.Auto -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                OrientationPref.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                OrientationPref.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }

    LaunchedEffect(ui.zapBanner, ch.url) {
        if (ui.zapBanner) { delay(3_500); ui.zapBanner = false }
    }

    LaunchedEffect(ui.digits) {
        if (ui.digits.isNotEmpty()) {
            delay(1_500)
            ui.digits.toIntOrNull()?.let { vm.zapToNumber(it) }
            ui.digits = ""
        }
    }

    LaunchedEffect(ui.seekHudRev) {
        if (ui.seekHud.isNotEmpty()) {
            delay(900)
            ui.seekHud = ""; ui.seekHudAcc = 0
        }
    }

    LaunchedEffect(ui.hudText) {
        if (ui.hudText.isNotEmpty()) {
            delay(if (ui.hudText.length > 20) 2_000 else 1_100)
            if (ui.hudText.isNotEmpty()) ui.hudText = ""
        }
    }

    LaunchedEffect(ui.lockHint) {
        if (ui.lockHint) { delay(1_400); ui.lockHint = false }
    }

    LaunchedEffect(ui.ping, ui.overlay, ui.panel, ui.sheet, ui.locked, ui.error, ui.resumeAt, ui.nextEp, ui.showJump, vm.playMode) {
        if (ui.overlay && ui.sheet == null && !ui.panel && !ui.locked && ui.error == null &&
            ui.resumeAt <= 0L && !ui.showJump && ui.nextEp == null
        ) {
            delay(if (dev.tv) 7_000L else if (vod) 5_000L else 3_500L)
            if (ui.overlay && ui.sheet == null && !ui.panel && !ui.locked && ui.error == null &&
                ui.resumeAt <= 0L && !ui.showJump && ui.nextEp == null && !(vod && !player.playWhenReady)
            ) ui.overlay = false
        }
    }

    LaunchedEffect(ui.overlay, ui.sheet, ui.panel, dev.tv, ui.duration > 0) {
        if (ui.overlay && ui.sheet == null && !ui.panel && !ui.locked && dev.tv) {
            delay(60)
            // Movies / episodes: land on the timeline so Left/Right scrub immediately.
            // Live: land on Play / Pause; Up / Down stay for changing the channel, the rewind / live buttons sit beside it.
            runCatching { if (vod && ui.duration > 0) timelineFocus.requestFocus() else playFocus.requestFocus() }
        } else if (!ui.overlay && ui.sheet == null && !ui.panel && ui.nextEp == null && !ui.ended && ui.resumeAt <= 0L && ui.error == null) {
            // Controls hid while a button had focus: hand the keys back to the player.
            runCatching { rootFocus.requestFocus() }
        }
    }
    // Optional automatic skipping of detected windows (Settings). Each window is auto-skipped once per episode,
    // so seeking back into it later shows the button again instead of jumping away.
    val autoSkipped = remember(ch.url) { mutableSetOf<Long>() }
    LaunchedEffect(autoSeg?.startMs, autoSeg?.kind, store.autoSkip, store.autoSkipCredits) {
        val sg = autoSeg ?: return@LaunchedEffect
        val allowed = if (sg.kind == SkipKind.Credits) store.autoSkipCredits else store.autoSkip
        if (!allowed || ui.locked || ui.resumeAt > 0L || ui.error != null) return@LaunchedEffect
        if (!autoSkipped.add(sg.startMs)) return@LaunchedEffect
        doSkip()
    }
    LaunchedEffect(ui.nextEp) { if (ui.nextEp != null) { delay(80); runCatching { nextFocus.requestFocus() } } }
    LaunchedEffect(ui.ended) { if (ui.ended) { delay(80); runCatching { endFocus.requestFocus() } } }

    LaunchedEffect(ui.nextEp) {
        val target = ui.nextEp ?: return@LaunchedEffect
        if (!store.autoNext || ui.sleepEnd) return@LaunchedEffect
        delay(5_000)
        if (ui.nextEp == target) { ui.nextEp = null; vm.playNext() }
    }

    LaunchedEffect(Unit) {
        while (true) { delay(30_000); vm.tickWatch(30) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            if (vm.sleepAt > 0 && System.currentTimeMillis() >= vm.sleepAt) {
                vm.sleepAt = 0L
                vm.stop()
                break
            }
        }
    }

    KeepScreenOn()

    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler {
        when {
            // One press closes ONE open layer; with nothing open it leaves. The resume prompt, the next-episode card,
            // the end card and error card no longer swallow Back (Back used to restart the movie / replay / cancel).
            popup != null -> {
                if (popupSub != null) popupSub = null else popup = null
                runCatching { timelineFocus.requestFocus() }
            }
            ui.sheet != null -> { ui.sheet = null; ui.sheetRev++; runCatching { rootFocus.requestFocus() } }
            ui.showJump -> ui.showJump = false
            ui.panel -> { ui.panel = false; runCatching { rootFocus.requestFocus() } }
            ui.locked -> { ui.lockHint = true; hud(S(R.string.a_8d3dacb8)) }
            (vod || live) && ui.overlay && dev.tv -> { ui.overlay = false; runCatching { rootFocus.requestFocus() } }
            ui.error != null || ui.ended -> vm.stop()
            else -> {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastBackAt <= BACK_EXIT_WINDOW_MS) vm.stop()
                else { lastBackAt = now; hud(S(R.string.player_back_again)) }
            }
        }
    }
}

private const val BACK_EXIT_WINDOW_MS = 2_000L

/** Waits before each automatic reopen of a dropped live channel. */
private val LIVE_RECONNECT_WAITS = longArrayOf(0L, 3_000L, 6_000L, 12_000L)

/** A live channel that has played and then receives no data at all for this long is reopened. */
private const val LIVE_DEAD_LINK_MS = 6_000L
