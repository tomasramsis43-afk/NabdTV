@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** The video surface: gestures, zoom / pan / rotation and the Media3 view. */
@Composable
internal fun PlayerCore.VideoLayer() {
        // Video layer: gestures + zoom/pan/rotation transform. No UI state is read as a key here.
        val rotationScale = if (ui.rotation % 180 != 0 && ui.surfaceW > 0 && ui.surfaceH > 0)
            minOf(ui.surfaceW, ui.surfaceH).toFloat() / maxOf(ui.surfaceW, ui.surfaceH) else 1f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = ui.zoom * rotationScale
                    scaleY = ui.zoom * rotationScale
                    translationX = ui.panX
                    translationY = ui.panY
                    rotationZ = ui.rotation.toFloat()
                }
                .then(
                    if (!ui.locked && !vm.inPip && store.gesturesEnabled) {
                        Modifier.playerGesturesV2(
                            key = listOf(ch.url, epoch, ui.aspect, live),
                            enabled = true,
                            seekEnabled = store.gestureSeek,
                            brightnessEnabled = store.gestureBrightness,
                            volumeEnabled = store.gestureVolume,
                            doubleTapEnabled = store.gestureDoubleTap,
                            pinchEnabled = store.gesturePinch,
                            panEnabled = store.gesturePan,
                            sensitivity = store.gestureSensitivity,
                            canSeek = { player.isCurrentMediaItemSeekable || player.duration > 0 },
                            duration = { ui.duration },
                            position = { player.currentPosition },
                            zoomed = { ui.zoom > 1.01f },
                            onTap = { ui.overlay = !ui.overlay; ui.ping++ },
                            onDoubleTap = { zone ->
                                if (zone == 0) actions.togglePlay()
                                else actions.seekBy(zone * ui.seekInterval * 1_000L)
                            },
                            onLongPress = { openSheet(PlayerTab.Playback) },
                            onSeekStart = {
                                feedback.kind = GestureKind.Seek
                                feedback.seekTarget = player.currentPosition
                                feedback.active = true
                            },
                            onSeekPreview = { target, delta ->
                                feedback.kind = GestureKind.Seek
                                feedback.seekTarget = target
                                feedback.seekDelta = delta
                                feedback.active = true
                            },
                            onSeekCommit = { target ->
                                player.seekTo(target)
                                ui.position = target
                                feedback.clear()
                            },
                            onBrightness = { delta ->
                                applyBrightness(ui.brightness + delta)
                                feedback.kind = GestureKind.Brightness
                                feedback.progress = ui.brightness
                                feedback.active = true
                            },
                            onVolume = { delta ->
                                applyVolumeDelta(delta)
                                feedback.kind = GestureKind.Volume
                                feedback.progress = ui.volume.toFloat() / ui.volumeMax.coerceAtLeast(1)
                                feedback.active = true
                            },
                            onZoom = { ratio, pan ->
                                val z = (ui.zoom * ratio).coerceIn(1f, 4f)
                                ui.zoom = z
                                val mx = (z - 1f) * (view?.width ?: 0) / 2f
                                val my = (z - 1f) * (view?.height ?: 0) / 2f
                                ui.panX = (ui.panX + pan.x).coerceIn(-mx, mx)
                                ui.panY = (ui.panY + pan.y).coerceIn(-my, my)
                                feedback.kind = GestureKind.Zoom
                                feedback.progress = (z - 1f) / 3f
                                feedback.active = true
                            },
                            onPan = { delta ->
                                val mx = (ui.zoom - 1f) * (view?.width ?: 0) / 2f
                                val my = (ui.zoom - 1f) * (view?.height ?: 0) / 2f
                                ui.panX = (ui.panX + delta.x).coerceIn(-mx, mx)
                                ui.panY = (ui.panY + delta.y).coerceIn(-my, my)
                                feedback.kind = GestureKind.Pan
                                feedback.active = true
                            },
                            onGestureEnd = { feedback.clear() }
                        )
                    } else Modifier.pointerInput(Unit) {
                        detectTapGestures(onTap = { ui.overlay = !ui.overlay; ui.ping++ })
                    }
                )
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { ui.surfaceW = it.width; ui.surfaceH = it.height }
            ) {
                val forced = ui.aspect.forcedRatio
                var boxW = maxWidth
                var boxH = maxHeight
                if (forced != null) {
                    if (boxW / boxH > forced) boxW = boxH * forced else boxH = boxW / forced
                }
                val resizeMode = when {
                    forced != null -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    ui.aspect == AspectMode.Smart -> smartMode(ui.videoAr, ui.surfaceW, ui.surfaceH)
                    else -> ui.aspect.resizeMode
                }
                AndroidView(
                    modifier = Modifier.size(boxW, boxH),
                    factory = { c ->
                        PlayerView(c).apply {
                            useController = false
                            this.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            this.player = player
                            view = this
                        }
                    },
                    update = {
                        it.player = player
                        it.useController = false
                        it.resizeMode = resizeMode
                        view = it
                    }
                )
            }
        }
}
