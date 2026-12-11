package com.nabd.tv

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator

/**
 * How much must be buffered before a live channel resumes after it ran dry.
 *
 * A live channel is sent at the speed it is watched, so the buffer only grows while the picture is paused. With a fixed
 * small wait, a shaky connection empties it again a few seconds later and the channel keeps cutting. Each cut in the last
 * [WINDOW_MS] adds [STEP_MS] to the wait (up to [cap]): the picture pauses a little longer once, then plays far longer
 * without cutting. When the connection settles, old cuts leave the window and the wait goes back down.
 * Starting a channel (zapping) is not affected: only resuming after a cut is.
 */
class RebufferLadder(private val baseMs: Long, private val cap: Long) {
    private val cuts = ArrayDeque<Long>()
    private var inCut = false
    private var lastCallMs = 0L

    /** Called for every playback check. Returns the buffer (ms) needed to resume now. */
    fun requiredMs(nowMs: Long, rebuffering: Boolean): Long {
        if (rebuffering && (!inCut || nowMs - lastCallMs > GAP_MS)) cuts.addLast(nowMs)   // a new cut started
        inCut = rebuffering
        lastCallMs = nowMs
        while (cuts.isNotEmpty() && nowMs - cuts.first() > WINDOW_MS) cuts.removeFirst()
        val extra = (cuts.size - 1).coerceAtLeast(0) * STEP_MS
        return (baseMs + extra).coerceAtMost(cap.coerceAtLeast(baseMs))
    }

    /** Recent cuts, for the stats overlay. */
    val recentCuts: Int get() = cuts.size

    companion object {
        const val STEP_MS = 3_000L
        const val WINDOW_MS = 3 * 60_000L
        private const val GAP_MS = 2_000L
    }
}

/**
 * The stock load control, except that resuming a live channel after a cut waits for the [RebufferLadder] amount.
 * Everything else (start-up buffer, loading, memory) is the wrapped [DefaultLoadControl]. Every call is forwarded by
 * hand: Kotlin's `by` delegation does not forward Java default methods, and LoadControl is mostly default methods.
 */
@UnstableApi
class LiveLoadControl(private val inner: DefaultLoadControl, private val ladder: RebufferLadder) : LoadControl {
    override fun onPrepared(playerId: PlayerId) = inner.onPrepared(playerId)
    override fun onTracksSelected(
        parameters: LoadControl.Parameters, trackGroups: TrackGroupArray, trackSelections: Array<out ExoTrackSelection?>
    ) = inner.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: PlayerId) = inner.onStopped(playerId)
    override fun onReleased(playerId: PlayerId) = inner.onReleased(playerId)
    override fun getAllocator(playerId: PlayerId): Allocator = inner.getAllocator(playerId)
    override fun getBackBufferDurationUs(playerId: PlayerId): Long = inner.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean = inner.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean = inner.shouldContinueLoading(parameters)
    override fun shouldContinuePreloading(
        playerId: PlayerId, timeline: Timeline, mediaPeriodId: MediaSource.MediaPeriodId, bufferedDurationUs: Long
    ): Boolean = inner.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val stock = inner.shouldStartPlayback(parameters)
        val needMs = ladder.requiredMs(android.os.SystemClock.elapsedRealtime(), parameters.rebuffering)
        if (!parameters.rebuffering || !stock) return stock
        var needUs = needMs * 1000L
        // HLS: never wait for more than most of the distance to the live edge, or the channel would drift out of its window.
        if (parameters.targetLiveOffsetUs != C.TIME_UNSET) needUs = needUs.coerceAtMost(parameters.targetLiveOffsetUs * 3 / 4)
        val buffered = (parameters.bufferedDurationUs / parameters.playbackSpeed.coerceAtLeast(0.1f)).toLong()
        return buffered >= needUs
    }
}
