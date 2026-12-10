package com.nabd.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class Ic {
    Home, Live, Movies, Series, Guide, Rec, Settings, User, Search, Refresh, Star, Play, Dice, Close, Download,
    Palette, Display, Speaker, Subtitles, Wifi, Profiles, Lock, Bell, Storage, Globe, Remote, Info, Mic,
    // Player and title actions (replace emoji glyphs, which some TV boxes cannot draw)
    Pause, Back, Stats, Pip, Unlock, Prev, Next, Rewind, Forward, Mute, Loop, ThumbUp, ThumbDown, Aspect, Speed
}

/** Icons that point "backwards" and must be mirrored in right-to-left layouts. */
private val Mirrored = setOf(Ic.Back)

/** One icon family for every screen size: 24-unit grid, 1.8 round strokes (same family as the reference's line icons). */
@Composable
fun NIcon(ic: Ic, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val flip = ic in Mirrored &&
        androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Canvas(modifier.size(size).then(if (flip) Modifier.scale(-1f, 1f) else Modifier)) {
        val s = this.size.minDimension / 24f
        val st = Stroke(width = 1.8f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * s, y * s)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tint, o(x1, y1), o(x2, y2), st.width, StrokeCap.Round)
        fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) =
            drawRoundRect(tint, o(x, y), Size(w * s, h * s), CornerRadius(r * s), st)
        fun poly(vararg p: Float, close: Boolean = false, fill: Boolean = false) {
            val path = Path().apply {
                moveTo(p[0] * s, p[1] * s)
                for (i in 2 until p.size step 2) lineTo(p[i] * s, p[i + 1] * s)
                if (close) close()
            }
            drawPath(path, tint, style = if (fill) Fill else st)
        }
        fun ring(cx: Float, cy: Float, r: Float) = drawCircle(tint, r * s, o(cx, cy), style = st)
        fun dot(cx: Float, cy: Float, r: Float) = drawCircle(tint, r * s, o(cx, cy))

        when (ic) {
            Ic.Home -> { poly(3f, 11f, 12f, 3f, 21f, 11f); poly(5.5f, 9.5f, 5.5f, 20f, 10f, 20f, 10f, 14f, 14f, 14f, 14f, 20f, 18.5f, 20f, 18.5f, 9.5f) }
            Ic.Live -> { rr(3f, 7f, 18f, 13f, 3f); poly(8f, 2.5f, 12f, 7f, 16f, 2.5f) }
            Ic.Movies -> { rr(3f, 4f, 18f, 16f, 3.5f); poly(10f, 9f, 15.5f, 12f, 10f, 15f, close = true) }
            Ic.Series -> { line(9.5f, 6f, 21f, 6f); line(9.5f, 12f, 21f, 12f); line(9.5f, 18f, 21f, 18f); dot(4.5f, 6f, 1.4f); dot(4.5f, 12f, 1.4f); dot(4.5f, 18f, 1.4f) }
            Ic.Guide -> { rr(3f, 5f, 18f, 16f, 3f); line(3f, 10f, 21f, 10f); line(8f, 3f, 8f, 7f); line(16f, 3f, 16f, 7f) }
            Ic.Rec -> { ring(12f, 12f, 9f); dot(12f, 12f, 4.2f) }
            Ic.Settings -> {
                line(3f, 7f, 21f, 7f); line(3f, 12f, 21f, 12f); line(3f, 17f, 21f, 17f)
                dot(15f, 7f, 2.4f); dot(8f, 12f, 2.4f); dot(16f, 17f, 2.4f)
            }
            Ic.User -> { ring(12f, 8f, 3.6f); drawArc(tint, 180f, 180f, false, o(5f, 13.5f), Size(14f * s, 14f * s), style = st) }
            Ic.Search -> { ring(10.5f, 10.5f, 6.5f); line(15.5f, 15.5f, 21f, 21f) }
            Ic.Refresh -> { drawArc(tint, -50f, 290f, false, o(4f, 4f), Size(16f * s, 16f * s), style = st); poly(16f, 2.5f, 19.5f, 5.5f, 16f, 8.5f) }
            Ic.Star -> {
                val pts = FloatArray(20)
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 9.5f else 4.2f
                    val a = -PI / 2 + i * PI / 5
                    pts[i * 2] = 12f + (r * cos(a)).toFloat(); pts[i * 2 + 1] = 12.5f + (r * sin(a)).toFloat()
                }
                poly(*pts, close = true)
            }
            Ic.Play -> poly(7f, 4.5f, 19f, 12f, 7f, 19.5f, close = true, fill = true)
            Ic.Dice -> { rr(4f, 4f, 16f, 16f, 3.5f); dot(9f, 9f, 1.3f); dot(15f, 15f, 1.3f); dot(12f, 12f, 1.3f) }
            Ic.Close -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            Ic.Download -> { line(12f, 4f, 12f, 15f); poly(7f, 11f, 12f, 16f, 17f, 11f); line(5f, 20f, 19f, 20f) }
            Ic.Palette -> {
                ring(12f, 12f, 8.2f)
                dot(12f, 7.4f, 1.3f); dot(7.9f, 10.4f, 1.3f); dot(9.2f, 15.6f, 1.3f); dot(15.4f, 15.4f, 1.3f)
            }
            Ic.Display -> {
                rr(3f, 4f, 18f, 12.5f, 2.6f)
                line(9f, 20f, 15f, 20f); line(12f, 16.5f, 12f, 20f)
            }
            Ic.Speaker -> {
                poly(4f, 9.5f, 8f, 9.5f, 13f, 5.5f, 13f, 18.5f, 8f, 14.5f, 4f, 14.5f, close = true)
                drawArc(tint, -55f, 110f, false, o(13f, 7f), Size(7f * s, 10f * s), style = st)
                drawArc(tint, -55f, 110f, false, o(13f, 4f), Size(10f * s, 16f * s), style = st)
            }
            Ic.Subtitles -> {
                rr(3f, 5f, 18f, 14f, 3f)
                line(6.5f, 11f, 10.5f, 11f); line(13f, 11f, 17.5f, 11f)
                line(6.5f, 15f, 12.5f, 15f); line(15f, 15f, 17.5f, 15f)
            }
            Ic.Wifi -> {
                drawArc(tint, 215f, 110f, false, o(3f, 3f), Size(18f * s, 18f * s), style = st)
                drawArc(tint, 215f, 110f, false, o(7f, 7f), Size(10f * s, 10f * s), style = st)
                dot(12f, 17.5f, 1.6f)
            }
            Ic.Profiles -> {
                ring(9.5f, 8.5f, 3.2f)
                drawArc(tint, 180f, 180f, false, o(3.5f, 13.5f), Size(12f * s, 12f * s), style = st)
                ring(17.2f, 9.4f, 2.4f)
                drawArc(tint, 200f, 140f, false, o(15.5f, 13.8f), Size(7f * s, 7f * s), style = st)
            }
            Ic.Lock -> {
                rr(5f, 10.5f, 14f, 9.5f, 2.6f)
                drawArc(tint, 180f, 180f, false, o(8f, 4f), Size(8f * s, 8f * s), style = st)
                line(8f, 8f, 8f, 10.5f); line(16f, 8f, 16f, 10.5f)
                dot(12f, 15.2f, 1.2f)
            }
            Ic.Bell -> {
                drawArc(tint, 180f, 180f, false, o(6.5f, 5f), Size(11f * s, 12f * s), style = st)
                line(7f, 11f, 7f, 15.5f); line(17f, 11f, 17f, 15.5f)
                line(4.5f, 16.5f, 19.5f, 16.5f); line(10f, 19.5f, 14f, 19.5f)
                line(12f, 3f, 12f, 4.5f)
            }
            Ic.Storage -> {
                rr(4f, 4f, 16f, 6.5f, 2f); rr(4f, 13.5f, 16f, 6.5f, 2f)
                dot(7.4f, 7.2f, 1f); line(11f, 7.2f, 17f, 7.2f)
                dot(7.4f, 16.7f, 1f); line(11f, 16.7f, 17f, 16.7f)
            }
            Ic.Globe -> {
                ring(12f, 12f, 8.4f)
                line(3.6f, 12f, 20.4f, 12f)
                drawOval(tint, o(8.2f, 3.6f), Size(7.6f * s, 16.8f * s), style = st)
            }
            Ic.Remote -> {
                rr(8f, 2.5f, 8f, 19f, 3f)
                dot(12f, 7f, 1.1f); dot(12f, 10.5f, 1.1f); dot(12f, 14f, 1.1f)
                drawArc(tint, -40f, 80f, false, o(16f, 3.5f), Size(5f * s, 5f * s), style = st)
            }
            Ic.Info -> {
                ring(12f, 12f, 8.4f)
                line(12f, 11f, 12f, 16.5f); dot(12f, 8f, 1.25f)
            }
            Ic.Mic -> {
                rr(9f, 3f, 6f, 11f, 3f)
                drawArc(tint, 0f, 180f, false, o(6f, 9f), Size(12f * s, 9f * s), style = st)
                line(12f, 18f, 12f, 21f); line(8.5f, 21f, 15.5f, 21f)
            }
            Ic.Pause -> { poly(6.5f, 5f, 10f, 5f, 10f, 19f, 6.5f, 19f, close = true, fill = true); poly(14f, 5f, 17.5f, 5f, 17.5f, 19f, 14f, 19f, close = true, fill = true) }
            Ic.Back -> { line(19f, 12f, 5.5f, 12f); poly(11f, 6f, 5f, 12f, 11f, 18f) }
            Ic.Stats -> { line(6f, 20f, 6f, 13f); line(12f, 20f, 12f, 5f); line(18f, 20f, 18f, 10f) }
            Ic.Pip -> { rr(3f, 5f, 18f, 14f, 2.5f); poly(12f, 12f, 18f, 12f, 18f, 16.5f, 12f, 16.5f, close = true, fill = true) }
            Ic.Unlock -> {
                rr(5f, 10.5f, 14f, 9.5f, 2.6f)
                drawArc(tint, 180f, 180f, false, o(8f, 2f), Size(8f * s, 8f * s), style = st)
                line(8f, 6f, 8f, 10.5f)
                dot(12f, 15.2f, 1.2f)
            }
            Ic.Prev -> { line(6f, 5f, 6f, 19f); poly(18f, 5f, 8.5f, 12f, 18f, 19f, close = true, fill = true) }
            Ic.Next -> { line(18f, 5f, 18f, 19f); poly(6f, 5f, 15.5f, 12f, 6f, 19f, close = true, fill = true) }
            Ic.Rewind -> { poly(11.5f, 6f, 3.5f, 12f, 11.5f, 18f, close = true, fill = true); poly(20.5f, 6f, 12.5f, 12f, 20.5f, 18f, close = true, fill = true) }
            Ic.Forward -> { poly(3.5f, 6f, 11.5f, 12f, 3.5f, 18f, close = true, fill = true); poly(12.5f, 6f, 20.5f, 12f, 12.5f, 18f, close = true, fill = true) }
            Ic.Mute -> {
                poly(3f, 9.5f, 7f, 9.5f, 12f, 5.5f, 12f, 18.5f, 7f, 14.5f, 3f, 14.5f, close = true)
                line(15.5f, 9.5f, 20.5f, 14.5f); line(20.5f, 9.5f, 15.5f, 14.5f)
            }
            Ic.Loop -> { rr(4f, 7f, 16f, 10f, 4f); poly(13f, 4f, 16f, 7f, 13f, 10f) }
            Ic.ThumbUp -> {
                rr(3f, 10f, 4f, 10f, 1.2f)
                poly(7f, 10f, 10.5f, 3.5f, 12.5f, 4f, 13f, 5.5f, 12.2f, 9f, 18.5f, 9f, 20.5f, 11f, 18.8f, 18.5f, 17f, 20f, 7f, 20f, close = true)
            }
            Ic.ThumbDown -> {
                rr(3f, 4f, 4f, 10f, 1.2f)
                poly(7f, 14f, 10.5f, 20.5f, 12.5f, 20f, 13f, 18.5f, 12.2f, 15f, 18.5f, 15f, 20.5f, 13f, 18.8f, 5.5f, 17f, 4f, 7f, 4f, close = true)
            }
            Ic.Aspect -> {
                poly(3f, 8.5f, 3f, 4f, 7.5f, 4f); poly(16.5f, 4f, 21f, 4f, 21f, 8.5f)
                poly(21f, 15.5f, 21f, 20f, 16.5f, 20f); poly(7.5f, 20f, 3f, 20f, 3f, 15.5f)
            }
            Ic.Speed -> { ring(12f, 13f, 7.5f); line(12f, 13f, 15f, 10f); line(10f, 3.5f, 14f, 3.5f) }
        }
    }
}
