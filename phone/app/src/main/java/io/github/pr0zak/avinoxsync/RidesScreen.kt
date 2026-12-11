package io.github.pr0zak.avinoxsync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A top bar for screens that are not tabs; no back arrow when [onBack] is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Bar(title: String, subtitle: String? = null, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(title, style = AvxType.num(22, FontWeight.Bold))
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** All rides, newest first, grouped by month with month totals. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RidesScreen(m: BikeModel, onRide: (Int) -> Unit) {
    val c = Avx.c
    val list = m.rides
    PullToRefreshBox(isRefreshing = m.refreshing, onRefresh = { m.refresh() }, modifier = Modifier.fillMaxSize()) {
        when {
            list == null && !m.ridesLoaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> {
                val rides = list.orEmpty()
                val months = rides.groupBy { r -> rideStartMs(r)?.let { Units.monthYear(it) } ?: "—" }
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "head") {
                        AppHead("Rides", "%,.0f %s in all".format(rides.sumOf { Units.dist(it.optDouble("distance_km", 0.0)) }, Units.distUnit)
                            .takeIf { rides.isNotEmpty() }) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                DisplayToggles()
                                Chip("All time · ${rides.size}", c.ink2, c.panel2, dot = false)
                            }
                        }
                    }
                    if (list == null) item(key = "err") {
                        Text("Could not read the rides on this phone", color = c.ink2, fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 24.dp).fillMaxWidth(), textAlign = TextAlign.Center)
                    } else if (rides.isEmpty()) item(key = "empty") {
                        Text("No rides yet", color = c.ink2, fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 24.dp).fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                    months.forEach { (month, rs) ->
                        item(key = "m:$month") {
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.Bottom) {
                                Text(month, style = AvxType.num(16), color = c.ink, modifier = Modifier.weight(1f))
                                Text(
                                    "${rs.size} ${if (rs.size == 1) "ride" else "rides"} · %,.1f ${Units.distUnit} · %,d ${Units.elevUnit}".format(
                                        rs.sumOf { Units.dist(it.optDouble("distance_km", 0.0)) },
                                        rs.sumOf { Units.elev(it.optDouble("ascent_m", 0.0)) }.toInt(),
                                    ),
                                    style = AvxType.mono, color = c.mute,
                                )
                            }
                        }
                        item(key = "l:$month") {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.panel)
                                    .border(1.dp, c.line, RoundedCornerShape(16.dp)),
                            ) {
                                if (month == months.keys.first()) {
                                    BatteryKey()
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                                }
                                rs.forEachIndexed { i, r ->
                                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                                    RideRow(r) { onRide(r.optInt("id")) }
                                }
                            }
                        }
                    }
                    item(key = "end") { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

private val DOW = SimpleDateFormat("EEE", Locale.US)

/** A ride in a list: day, distance · moving time · climb, battery start→end bar, battery and avg heart rate. */
@Composable
fun RideRow(r: JSONObject, onClick: () -> Unit) {
    val c = Avx.c
    val start = rideStartMs(r)
    val mi = r.doubleOrNull("distance_km")?.let { Units.dist(it) }
    val ft = r.doubleOrNull("ascent_m")?.let { Units.elev(it).toInt() }
    val secs = r.intOrNull("moving_time_s")
    val b0 = r.intOrNull("battery_start"); val b1 = r.intOrNull("battery_end")
    val hr = r.intOrNull("avg_heart_rate")?.takeIf { it > 0 }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(start?.let { java.util.Calendar.getInstance().apply { timeInMillis = it }.get(java.util.Calendar.DAY_OF_MONTH).toString() } ?: "—",
                style = AvxType.num(19), color = c.ink)
            Text(start?.let { DOW.format(Date(it)).uppercase() } ?: "", style = AvxType.mono, fontSize = 11.sp, color = c.mute)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(mi?.let { "%.1f %s".format(it, Units.distUnit) } ?: "—", style = AvxType.num(15), color = c.ink)
                Spacer(Modifier.width(6.dp))
                Text(
                    listOfNotNull(secs?.let { hmm(it) }, ft?.let { "%,d %s".format(it, Units.elevUnit) }, start?.let { Units.time(it) }).joinToString(" · "),
                    fontSize = 12.sp, color = c.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (b0 != null && b1 != null) BatteryDropBar(b0, b1)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (b0 != null && b1 != null) Text("$b0→$b1%", style = AvxType.mono, fontSize = 11.5.sp,
                color = if (b1 <= 20) c.crit else c.mute)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Favorite, contentDescription = "Average heart rate",
                    tint = if (hr != null) c.ink else c.mute, modifier = Modifier.size(11.dp))
                Spacer(Modifier.width(3.dp))
                Text(hr?.toString() ?: "—", style = AvxType.num(14), color = if (hr != null) c.ink else c.mute)
            }
        }
    }
}

/** Explains the row bars and the two numbers at the end of each row. */
@Composable
private fun BatteryKey() {
    val c = Avx.c
    Row(
        Modifier.fillMaxWidth().background(c.panel2).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Spacer(Modifier.width(50.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Battery used, end to start", style = AvxType.label, color = c.ink2)
            // Labels centred on the 20% and 50% marks drawn on every row's bar.
            Layout(
                content = {
                    Text("0%", style = AvxType.mono, fontSize = 11.sp, color = c.mute)
                    Text("20", style = AvxType.mono, fontSize = 11.sp, color = c.crit)
                    Text("50", style = AvxType.mono, fontSize = 11.sp, color = c.mute)
                    Text("100%", style = AvxType.mono, fontSize = 11.sp, color = c.mute)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { ms, cons ->
                val ps = ms.map { it.measure(cons.copy(minWidth = 0)) }
                val w = cons.maxWidth
                layout(w, ps.maxOf { it.height }) {
                    ps[0].place(0, 0)
                    ps[1].place((w * 0.2f - ps[1].width / 2f).toInt(), 0)
                    ps[2].place((w * 0.5f - ps[2].width / 2f).toInt(), 0)
                    ps[3].place(w - ps[3].width, 0)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Text("BATT\nAVG HR", style = AvxType.mono, fontSize = 11.sp, color = c.mute, textAlign = TextAlign.End)
    }
}
