package io.github.pr0zak.avinoxsync

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.getValue

/** A card: panel colour, hairline border, rounded corners. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: Dp = 14.dp, content: @Composable () -> Unit) {
    val c = Avx.c
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.panel)
            .border(1.dp, c.line, RoundedCornerShape(18.dp)).padding(padding),
    ) { content() }
}

/**
 * True when the system's "Remove animations" setting is on. Looping animations
 * (glows, blinks, the charging cells) then hold still.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember {
        android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** A small sentence-case label above a value. */
@Composable
fun Lbl(text: String, modifier: Modifier = Modifier, color: Color = Avx.c.ink2) {
    Text(text, style = AvxType.label, color = color, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A condensed instrument number with an optional smaller unit after it. */
@Composable
fun Num(
    value: String, size: Int, modifier: Modifier = Modifier, unit: String? = null,
    color: Color = Avx.c.ink, weight: FontWeight = FontWeight.SemiBold,
) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(value, style = AvxType.num(size, weight), color = color, maxLines = 1)
        if (unit != null) {
            Text(
                unit, fontSize = (size * 0.5f).coerceAtLeast(10f).sp, fontWeight = FontWeight.Medium, color = Avx.c.ink2,
                modifier = Modifier.padding(start = 2.dp, bottom = (size * 0.08f).dp), maxLines = 1,
            )
        }
    }
}

/** A rounded pill with a dot. */
@Composable
fun Chip(text: String, color: Color, background: Color, modifier: Modifier = Modifier, dot: Boolean = true) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = color, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Checking / On / Off / Not nearby. */
@Composable
fun StateChip(st: BikeBle.State?) {
    val c = Avx.c
    when {
        st == null -> Chip("Checking", c.ink2, c.panel2)
        st.reach == BikeBle.Reach.ON -> Chip("On", c.accent, c.accentSoft)
        st.reach == BikeBle.Reach.OFF -> Chip("Off", c.warn, c.warn.copy(alpha = 0.14f))
        else -> Chip("Not nearby", c.ink2, c.panel2)
    }
}

/** A screen's title row: big condensed title, optional subtitle, something on the right. */
@Composable
fun AppHead(title: String, subtitle: String? = null, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = AvxType.num(26, FontWeight.Bold), color = Avx.c.ink)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = Avx.c.mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        right()
    }
}

/**
 * Two small slider switches for the header: units (mi ↔ km) and theme (sun ↔ moon). The thumb
 * sits under the choice in use; a tap switches. Both save the same settings as Settings →
 * Display, where "As phone" can be picked again.
 */
@Composable
fun DisplayToggles() {
    val c = Avx.c
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = Prefs(context)
    @Composable
    fun slider(label: String, right: Boolean, onToggle: () -> Unit, left: @Composable () -> Unit, rightContent: @Composable () -> Unit) {
        val x by androidx.compose.animation.core.animateDpAsState(if (right) 30.dp else 2.dp, label = "thumb")
        Box(
            Modifier.minimumInteractiveComponentSize().width(60.dp).height(32.dp).clip(RoundedCornerShape(50)).background(c.panel2)
                .border(1.dp, c.line, RoundedCornerShape(50))
                .toggleable(value = right, role = Role.Switch, onValueChange = { onToggle() })
                .semantics { contentDescription = label },
        ) {
            Box(Modifier.offset(x = x, y = 2.dp).size(28.dp).clip(CircleShape).background(c.accentSoft).border(1.dp, c.accent.copy(alpha = 0.5f), CircleShape))
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { left() }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { rightContent() }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val metric = Units.metric
        slider("Metric units", metric, { Units.metric = !metric; prefs.metric = !metric; SyncWidget.refresh(context) },
            { Text("mi", style = AvxType.mono, fontSize = 11.sp, color = if (!metric) c.accent else c.mute) },
            { Text("km", style = AvxType.mono, fontSize = 11.sp, color = if (metric) c.accent else c.mute) })
        val dark = c.dark
        slider("Dark theme", dark, { val next = if (dark) "light" else "dark"; ThemeMode.choice = next; prefs.theme = next },
            { Icon(Icons.Filled.LightMode, null, Modifier.size(15.dp), tint = if (!dark) c.accent else c.mute) },
            { Icon(Icons.Filled.DarkMode, null, Modifier.size(15.dp), tint = if (dark) c.accent else c.mute) })
    }
}

/** Faint contour lines behind a card, like a topo map. */
fun Modifier.topo(color: Color, seed: Int = 3): Modifier = this.drawBehind {
    val rnd = java.util.Random(seed.toLong())
    val centres = List(2) { Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height) }
    val step = maxOf(size.width, size.height) / 12f
    centres.forEach { c0 ->
        for (k in 1 until 10) {
            val path = Path()
            val r0 = k * step
            for (a in 0..64) {
                val t = a / 64f * 6.2832f
                val rr = r0 * (1 + 0.12f * sin(t * 3 + k * 0.7f) + 0.06f * sin(t * 7 + k))
                val x = c0.x + cos(t) * rr; val y = c0.y + sin(t) * rr * 0.8f
                if (a == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(1.dp.toPx()))
        }
    }
}

/** A ride's route as a plain line, fitted to the box. */
@Composable
fun MiniRoute(track: List<Pair<Double, Double>>, modifier: Modifier, color: Color = Avx.c.accent) {
    val c = Avx.c
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(c.mapBg).topo(c.topo, 7)) {
        if (track.size < 2) return@Canvas
        val lat = track.map { it.first }; val lon = track.map { it.second }
        val midLat = Math.toRadians((lat.min() + lat.max()) / 2)
        val xs = lon.map { it * cos(midLat) }
        val x0 = xs.min(); val x1 = xs.max(); val y0 = lat.min(); val y1 = lat.max()
        val pad = 10.dp.toPx()
        val span = maxOf(x1 - x0, y1 - y0).takeIf { it > 0 } ?: return@Canvas
        val scale = (minOf(size.width, size.height) - 2 * pad) / span
        val ox = (size.width - (x1 - x0) * scale) / 2
        val oy = (size.height - (y1 - y0) * scale) / 2
        val step = (track.size / 400).coerceAtLeast(1)
        val path = Path()
        track.indices.filter { it % step == 0 || it == track.lastIndex }.forEachIndexed { j, i ->
            val x = (ox + (xs[i] - x0) * scale).toFloat()
            val y = (oy + (y1 - lat[i]) * scale).toFloat()
            if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Color.Black.copy(alpha = 0.25f), style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Battery start→end as a bar on a 0–100 track (red when it ended below 20%). */
@Composable
fun BatteryDropBar(start: Int, end: Int, modifier: Modifier = Modifier) {
    val c = Avx.c
    val col = if (end <= 20) c.crit else c.accent
    // The track is 0–100% battery; the filled part spans end→start. Faint marks at
    // 50% and at the 20% low line stick out above and below the track.
    Canvas(modifier.fillMaxWidth().height(9.dp)) {
        val th = 5.dp.toPx(); val top = (size.height - th) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(th / 2)
        val tick = 1.dp.toPx()
        drawRect(c.line, Offset(size.width * 0.5f - tick / 2, 0f), androidx.compose.ui.geometry.Size(tick, size.height))
        drawRect(c.crit.copy(alpha = 0.45f), Offset(size.width * 0.2f - tick / 2, 0f), androidx.compose.ui.geometry.Size(tick, size.height))
        drawRoundRect(c.panel2, Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, th), r)
        val lo = end.coerceIn(0, 100) / 100f; val hi = start.coerceIn(0, 100) / 100f
        if (hi > lo) drawRoundRect(col, Offset(size.width * lo, top), androidx.compose.ui.geometry.Size(size.width * (hi - lo), th), r)
    }
}

fun rideStartMs(r: JSONObject): Long? = isoMs(r.optString("start"))

/** Moving time as "1:41" (h:mm). */
fun hmm(s: Int): String = "%d:%02d".format(s / 3600, (s % 3600) / 60)

fun JSONObject.intOrNull(k: String): Int? = if (!has(k) || isNull(k)) null else optInt(k)
fun JSONObject.doubleOrNull(k: String): Double? = if (!has(k) || isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }
