package io.github.pr0zak.avinoxsync

import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView

/*
 * Life-like FOX adjuster dials.
 *
 * Every FOX click adjuster is counted OUT (counter-clockwise) from fully
 * closed (the clockwise stop). The dial is drawn the way the rider sees the
 * knob, so the knob turns counter-clockwise as the click count grows: 0
 * clicks sits at the clockwise end of a 270 degree sweep and the maximum at
 * the counter-clockwise end. The sweep is a readable stand-in for the real
 * travel, not the knob's true angle per click.
 *
 * The drawing is flat: each knob is one solid fill of the hardware colour with
 * a white pointer notch. The fixed scale has exactly one tick per click at the
 * same angle the pointer uses, so the pointer lands on its tick. The base disc
 * and idle ticks take the app theme colours; the hardware colours do not change.
 */

/** Anodised knob colours (flat fill) and the scale accent; the same in both themes. */
enum class DialHue(val fill: Color, val accent: Color) {
    Blue(Color(0xFF2F6FE0), Color(0xFF5B9BFF)),
    Red(Color(0xFFD6352F), Color(0xFFFF6B62)),
    /** Black anodised knob with a blue (compression) scale, the GRIP X2 inner LSC knob. */
    Black(Color(0xFF2A2D33), Color(0xFF5B9BFF)),
}

/** Which knob of a concentric pair is being edited. */
enum class DialFocus { Outer, Inner }

private const val SWEEP = 270f
private const val A0 = 135f
private val NumIdle = Color(0xFF8A909A)
/** Gap between the outer ring and the inner knob (hardware, both themes). */
private val RingGap = Color(0xFF121418)
private val CapBlack = Color(0xFF2A2D33)

/** Theme colours the dial needs, read in composition and passed to the draw code. */
private class DialTheme(val base: Color, val line: Color, val tick: Color, val ink: Color)

@Composable
private fun dialTheme(): DialTheme { val c = Avx.c; return DialTheme(c.panel2, c.line, c.mute, c.ink) }

/** Degrees clockwise from 12 o'clock for a click count. */
fun dialAngle(clicks: Int, max: Int): Float = A0 - clicks * (SWEEP / max)

private fun polar(c: Offset, r: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset(c.x + r * sin(a).toFloat(), c.y - r * cos(a).toFloat())
}

/** Angle of a touch point, degrees clockwise from 12 o'clock, in (-180, 180]. */
private fun touchAngle(c: Offset, p: Offset): Float =
    Math.toDegrees(atan2((p.x - c.x).toDouble(), (c.y - p.y).toDouble())).toFloat()

/**
 * A flat knob: one solid fill and a white pointer notch from radius [from] to
 * [to], rotated to the setting so the notch points at that click's tick.
 */
private fun DrawScope.knob(
    center: Offset, r: Float, deg: Float, hue: DialHue, from: Float, to: Float, alpha: Float,
    notchW: Float = r * 0.18f, fillAlpha: Float = alpha,
) {
    drawCircle(hue.fill, r, center, alpha = fillAlpha)
    rotate(deg, center) {
        val w = notchW.coerceAtLeast(2f)
        drawRoundRect(Color.White, Offset(center.x - w / 2, center.y - to), Size(w, to - from), CornerRadius(w / 2), alpha = alpha)
    }
}

private fun DrawScope.centeredText(tm: TextMeasurer, text: String, at: Offset, style: TextStyle, align: Int = 0) {
    val l = tm.measure(text, style)
    val x = when (align) { -1 -> at.x - l.size.width; 1 -> at.x; else -> at.x - l.size.width / 2f }
    drawText(l, topLeft = Offset(x, at.y - l.size.height / 2f))
}

/** The fixed scale: one tick per click, 0..max, at the angle the pointer uses. */
private fun DrawScope.bezel(
    tm: TextMeasurer, t: DialTheme, c: Offset, r: Float, max: Int, value: Int, profile: Int?, accent: Color, every: Int, numbers: Boolean,
    numColor: Color = NumIdle, alpha: Float = 1f,
) {
    val u = size.minDimension / 250f
    for (i in 0..max) {
        val a = dialAngle(i, max)
        val on = i == value
        drawLine(
            if (on) accent else t.tick, polar(c, r, a), polar(c, r + (if (on) 10f else 5f) * u.coerceAtLeast(0.6f), a),
            strokeWidth = (if (on) 3f else 1.5f) * u.coerceAtLeast(0.8f) * density / 2.6f, cap = StrokeCap.Round, alpha = alpha,
        )
        if (numbers && (i % every == 0 || i == max)) {
            centeredText(
                tm, "$i", polar(c, r + 19f * u, a),
                TextStyle(fontSize = if (on) 13.sp else 11.sp, fontFamily = if (on) NumFont else MonoFont, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = (if (on) accent else numColor).let { it.copy(alpha = it.alpha * alpha) }),
            )
        }
    }
    if (profile != null && profile != value) {
        // Dashed ring around the profile's tick, in the theme ink so it shows on light and dark.
        drawCircle(
            t.ink, radius = 4.5f * u.coerceAtLeast(0.7f) * density / 2.6f * 1.4f, center = polar(c, r + 3f * u, dialAngle(profile, max)),
            style = Stroke(width = 1.6f * density / 2.6f * 1.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))), alpha = alpha,
        )
    }
}

/**
 * The inner knob's scale, printed on the ring face just outside the inner
 * knob: one tick per click, static (it does not turn with the ring), white so
 * it reads on the blue or red ring.
 */
private fun DrawScope.innerScale(c: Offset, r: Float, len: Float, max: Int, value: Int, profile: Int?, alpha: Float) {
    val sw = (size.minDimension / 250f).coerceAtLeast(0.8f) * density / 2.6f
    for (i in 0..max) {
        val a = dialAngle(i, max)
        val on = i == value
        drawLine(
            Color.White, polar(c, r, a), polar(c, r + if (on) len * 1.7f else len, a),
            strokeWidth = (if (on) 2.4f else 1.2f) * sw, cap = StrokeCap.Round, alpha = (if (on) 1f else 0.7f) * alpha,
        )
    }
    if (profile != null && profile != value) {
        drawCircle(
            Color.White, radius = len * 0.75f, center = polar(c, r + len * 0.6f, dialAngle(profile, max)),
            style = Stroke(width = 1.4f * sw * 1.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 3f))), alpha = alpha,
        )
    }
}

private fun DrawScope.baseDisc(t: DialTheme, c: Offset, r: Float) {
    drawCircle(t.base, r, c)
    drawCircle(t.line, r, c, style = Stroke(1f * density / 1.5f))
}

/** Curved arrows: counter-clockwise (clicks out) on the left, clockwise (clicks in) on the right. */
private fun DrawScope.turnArrows(tm: TextMeasurer, c: Offset, r: Float, outWord: String, inWord: String, col: Color = Color(0xFF9AA1AB)) {
    val sw = 2f * density / 1.5f
    fun arc(from: Float, to: Float) {
        val left = minOf(from, to)
        drawArc(col, startAngle = left - 90f, sweepAngle = abs(to - from), useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r), style = Stroke(sw, cap = StrokeCap.Round))
        val p = polar(c, r, to)
        val a = Math.toRadians(to.toDouble())
        var dir = Offset(cos(a).toFloat(), sin(a).toFloat()) // clockwise tangent
        if (to < from) dir = Offset(-dir.x, -dir.y)
        val n = Offset(-dir.y, dir.x)
        val h = 7f * density / 1.5f
        val path = Path().apply {
            moveTo(p.x + dir.x * h, p.y + dir.y * h)
            lineTo(p.x + n.x * h * 0.6f, p.y + n.y * h * 0.6f)
            lineTo(p.x - n.x * h * 0.6f, p.y - n.y * h * 0.6f)
            close()
        }
        drawPath(path, col)
    }
    arc(-20f, -60f)
    arc(20f, 60f)
    val st = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = MonoFont, color = col)
    centeredText(tm, "↺ $outWord", polar(c, r + 12f * density / 1.5f, -42f), st, align = -1)
    centeredText(tm, "$inWord ↻", polar(c, r + 12f * density / 1.5f, 42f), st, align = 1)
}

/**
 * Turns a drag around the dial centre into click changes, like turning the
 * real knob: clockwise drag = clicks in, counter-clockwise = clicks out.
 */
private fun Modifier.turnable(enabled: Boolean, key: Any, max: Int, value: () -> Int, onChange: (Int) -> Unit): Modifier =
    if (!enabled) this else this.semantics {
        // TalkBack: the dial is a slider of clicks out from fully closed.
        stateDescription = "${value()} of $max clicks out"
        progressBarRangeInfo = ProgressBarRangeInfo(value().toFloat(), 0f..max.toFloat(), steps = (max - 1).coerceAtLeast(0))
        setProgress { target ->
            val v = target.roundToInt().coerceIn(0, max)
            if (v != value()) { onChange(v); true } else false
        }
    }.pointerInput(key, max) {
        val step = SWEEP / max
        awaitEachGesture {
            val down = awaitFirstDown()
            val c = Offset(size.width / 2f, size.height / 2f)
            if ((down.position - c).getDistance() < size.width * 0.12f) return@awaitEachGesture
            val start = value()
            var last = touchAngle(c, down.position)
            var acc = 0f
            down.consume()
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed) break
                val now = touchAngle(c, ch.position)
                var d = now - last
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                acc += d
                last = now
                val v = (start - (acc / step).roundToInt()).coerceIn(0, max)
                if (v != value()) onChange(v)
                ch.consume()
            }
        }
    }

/**
 * Feedback for a dial being edited: a slow glow pulse (0..1) on the part in focus, and on
 * each click a click sound, a clock-tick vibration and a short brighter flash (0..1). The
 * first value shown makes no sound. Returns (pulse, flash).
 */
@Composable
private fun clickFeedback(value: Int, enabled: Boolean): Pair<Float, Float> {
    if (!enabled) return 0f to 0f
    val view = LocalView.current
    val audio = remember { view.context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val pulse by rememberInfiniteTransition(label = "glow").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "pulse",
    )
    val flash = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(value) {
        if (first) { first = false; return@LaunchedEffect }
        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        audio.playSoundEffect(android.media.AudioManager.FX_KEY_CLICK, 0.6f)
        flash.snapTo(1f)
        flash.animateTo(0f, tween(320))
    }
    return pulse to flash.value
}

/** A glowing ring at radius [r] around the part being edited. */
private fun DrawScope.focusGlow(c: Offset, r: Float, color: Color, pulse: Float, flash: Float, width: Float) {
    // A soft ring in the part's own colour that breathes: faint at rest, bright at the top
    // of each pulse, and brighter still for a moment on each click.
    val a = (0.12f + 0.62f * pulse + 0.5f * flash).coerceAtMost(1f)
    drawCircle(color.copy(alpha = a * 0.35f), r, c, style = Stroke(width * (2.2f + 1.8f * pulse + 1.5f * flash)))
    drawCircle(color.copy(alpha = a), r, c, style = Stroke(width))
}

/** One knob on its scale (shock LSC / LSR). */
@Composable
fun AdjusterDial(
    value: Int,
    max: Int,
    hue: DialHue,
    modifier: Modifier = Modifier,
    profile: Int? = null,
    numbers: Boolean = true,
    every: Int = 2,
    arrows: Pair<String, String>? = null,
    /** Scale numbers and turn arrows; defaults suit the dark theme. */
    labelColor: Color = NumIdle,
    onValueChange: ((Int) -> Unit)? = null,
) {
    val tm = rememberTextMeasurer()
    val t = dialTheme()
    val cur by rememberUpdatedState(value)
    val cb by rememberUpdatedState(onValueChange)
    val (pulse, flash) = clickFeedback(value, onValueChange != null)
    Canvas(
        modifier.turnable(onValueChange != null, "single", max, { cur }) { cb?.invoke(it) },
    ) {
        val d = size.minDimension
        val s = if (arrows != null) d * 0.74f else d
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = s * 0.27f
        baseDisc(t, c, r + s * 0.025f)
        bezel(tm, t, c, r + s * 0.035f, max, value, profile, hue.accent, every, numbers, labelColor)
        knob(c, r, dialAngle(value, max), hue, r * 0.28f, r * 0.9f, 1f)
        if (onValueChange != null) focusGlow(c, r + s * 0.012f, hue.accent, pulse, flash, s * 0.012f)
        if (arrows != null) turnArrows(tm, c, s * 0.5f + d * 0.03f, arrows.first, arrows.second, labelColor)
    }
}

/** FOX GRIP X2 concentric pair: outer ring = high speed, inner knob = low speed. */
@Composable
fun ConcentricDial(
    outer: Int,
    outerMax: Int,
    inner: Int,
    innerMax: Int,
    hue: DialHue,
    modifier: Modifier = Modifier,
    outerProfile: Int? = null,
    innerProfile: Int? = null,
    innerHue: DialHue = hue,
    focus: DialFocus? = null,
    numbers: Boolean = true,
    arrows: Pair<String, String>? = null,
    /** Scale numbers and turn arrows; defaults suit the dark theme. */
    labelColor: Color = NumIdle,
    onValueChange: ((Int) -> Unit)? = null,
) {
    val tm = rememberTextMeasurer()
    val t = dialTheme()
    val curOuter by rememberUpdatedState(outer)
    val curInner by rememberUpdatedState(inner)
    val cb by rememberUpdatedState(onValueChange)
    val editMax = if (focus == DialFocus.Inner) innerMax else outerMax
    val editing = onValueChange != null && focus != null
    val (pulse, flash) = clickFeedback(if (focus == DialFocus.Inner) inner else outer, editing)
    Canvas(
        modifier.turnable(onValueChange != null && focus != null, focus ?: "none", editMax, {
            if (focus == DialFocus.Inner) curInner else curOuter
        }) { cb?.invoke(it) },
    ) {
        val d = size.minDimension
        val s = if (arrows != null) d * 0.74f else d
        val c = Offset(size.width / 2f, size.height / 2f)
        val bigR = s * 0.30f
        val smallR = s * 0.16f
        val hole = smallR + s * 0.01f
        val len = s * 0.03f
        val dimO = if (focus == DialFocus.Inner) 0.45f else 1f
        val dimI = if (focus == DialFocus.Outer) 0.45f else 1f
        // Both scales always show: the outer ring's outside the ring, the inner
        // knob's on the ring face. The ring is only lightly dimmed while the
        // inner knob is edited so the inner scale on it stays readable.
        baseDisc(t, c, bigR + s * 0.025f)
        // The numbered scale belongs to the adjuster being edited: the inner
        // knob's clicks while it has focus, otherwise the outer ring's.
        if (focus == DialFocus.Inner) bezel(tm, t, c, bigR + s * 0.035f, innerMax, inner, innerProfile, innerHue.accent, 4, numbers, labelColor, 1f)
        else bezel(tm, t, c, bigR + s * 0.035f, outerMax, outer, outerProfile, hue.accent, if (outerMax <= 8) 1 else 2, numbers, labelColor, dimO)
        knob(c, bigR, dialAngle(outer, outerMax), hue, hole + len * 1.7f + s * 0.015f, bigR - s * 0.012f, dimO,
            notchW = s * 0.026f, fillAlpha = if (focus == DialFocus.Inner) 0.75f else 1f)
        innerScale(c, hole + s * 0.006f, len, innerMax, inner, innerProfile, dimI)
        drawCircle(RingGap, hole, c)
        knob(c, smallR, dialAngle(inner, innerMax), innerHue, smallR * 0.28f, smallR * 0.9f, dimI)
        // The part being edited glows: the outer ring's rim, or a ring round the inner knob.
        if (editing) {
            if (focus == DialFocus.Inner) focusGlow(c, smallR + s * 0.012f, innerHue.accent, pulse, flash, s * 0.012f)
            else focusGlow(c, bigR + s * 0.004f, hue.accent, pulse, flash, s * 0.012f)
        }
        if (arrows != null) turnArrows(tm, c, s * 0.5f + d * 0.03f, arrows.first, arrows.second, labelColor)
    }
}

/** Black air-spring top cap with the orange Schrader valve cover. */
@Composable
fun AirCap(modifier: Modifier = Modifier) {
    val t = dialTheme()
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.33f
        baseDisc(t, c, r * 1.18f)
        drawCircle(CapBlack, r, c)
        for (i in 0 until 6) drawCircle(Color(0xFF17191D), r * 0.07f, polar(c, r * 0.8f, i * 60f))
        drawCircle(Color(0xFFEB6834), r * 0.32f, c)
        drawCircle(Color(0xFF2A1A12), r * 0.14f, c)
    }
}
