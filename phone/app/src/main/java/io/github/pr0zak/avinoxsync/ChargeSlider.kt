package io.github.pr0zak.avinoxsync

import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * A line from the lowest to the highest stop with a dot at each allowed
 * value, placed in proportion to the value (95 and 100 sit close). Drag or
 * tap; on release it snaps to the nearest stop and calls [onPick] if that
 * differs from [value]. [value] null = not known yet (no thumb).
 */
@Composable
fun ChargeSlider(stops: List<Int>, value: Int?, enabled: Boolean, onPick: (Int) -> Unit) {
    val lo = stops.first().toFloat()
    val hi = stops.last().toFloat()
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = drag ?: value?.toFloat()
    val nearest = { v: Float -> stops.minBy { abs(it - v) } }

    val active = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val onActive = MaterialTheme.colorScheme.onPrimary
    val inset = 16.dp

    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp)) {
            val wPx = constraints.maxWidth.toFloat()
            val insetPx = with(LocalDensity.current) { inset.toPx() }
            val span = wPx - 2 * insetPx
            val toX = { v: Float -> insetPx + (v - lo) / (hi - lo) * span }
            val toV = { x: Float -> (lo + (x - insetPx) / span * (hi - lo)).coerceIn(lo, hi) }
            Canvas(
                Modifier.fillMaxWidth().height(48.dp)
                    // TalkBack: a slider over the allowed stops; swipe up/down moves one stop.
                    .semantics {
                        contentDescription = "Max charge"
                        stateDescription = value?.let { "$it%" } ?: "Not known"
                        progressBarRangeInfo = ProgressBarRangeInfo(value?.toFloat() ?: lo, lo..hi, steps = (stops.size - 2).coerceAtLeast(0))
                        if (!enabled) disabled()
                        setProgress { target ->
                            val pick = nearest(target)
                            if (enabled && pick != value) { onPick(pick); true } else false
                        }
                    }
                    .pointerInput(enabled, value) {
                        if (!enabled) return@pointerInput
                        detectTapGestures { o ->
                            val pick = nearest(toV(o.x))
                            if (pick != value) onPick(pick)
                        }
                    }
                    .pointerInput(enabled, value) {
                        if (!enabled) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { o -> drag = toV(o.x) },
                            onHorizontalDrag = { ch, _ -> drag = toV(ch.position.x) },
                            onDragEnd = {
                                val pick = drag?.let(nearest)
                                drag = null
                                if (pick != null && pick != value) onPick(pick)
                            },
                            onDragCancel = { drag = null },
                        )
                    },
            ) {
                val y = size.height / 2
                drawLine(track, Offset(toX(lo), y), Offset(toX(hi), y), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
                if (shown != null) {
                    drawLine(active, Offset(toX(lo), y), Offset(toX(shown), y), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
                }
                stops.forEach { s ->
                    val on = shown != null && s <= shown + 0.01f
                    drawCircle(if (on) onActive else active.copy(alpha = 0.55f), radius = 4.dp.toPx(), center = Offset(toX(s.toFloat()), y))
                }
                if (shown != null) {
                    drawCircle(active, radius = 13.dp.toPx(), center = Offset(toX(shown), y))
                    drawCircle(onActive, radius = 5.dp.toPx(), center = Offset(toX(shown), y))
                }
            }
        }
        // Labels under the dots.
        BoxWithConstraints(Modifier.fillMaxWidth().height(22.dp)) {
            val w = maxWidth
            val span = w - inset * 2
            stops.forEach { s ->
                val x = inset + span * ((s - lo) / (hi - lo))
                val sel = (drag?.let(nearest) ?: value) == s
                Box(Modifier.offset(x = x - 24.dp).width(48.dp)) {
                    Text(
                        "$s%", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
