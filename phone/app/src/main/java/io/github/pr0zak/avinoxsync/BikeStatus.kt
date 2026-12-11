package io.github.pr0zak.avinoxsync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp


private data class StatusLook(val word: String, val color: Color)

@Composable
private fun look(st: BikeBle.State?): StatusLook {
    val c = Avx.c
    return when {
        st == null -> StatusLook("Checking", c.ink2)
        st.reach == BikeBle.Reach.ON -> StatusLook("On", c.accent)
        st.reach == BikeBle.Reach.OFF -> StatusLook("Off", c.warn)
        else -> StatusLook("Not nearby", c.ink2)
    }
}

/**
 * The bike's state as a small round icon with a coloured dot (mint on, amber off, grey
 * checking or not nearby), plus the live battery while the bike is on. A tap opens a
 * sheet with the details and Sync now.
 */
@Composable
fun BikeStatus(m: BikeModel) {
    val c = Avx.c
    val l = look(m.state)
    var open by remember { mutableStateOf(false) }
    val batt = m.battery()
    Box {
        Row(
            Modifier.minimumInteractiveComponentSize().height(32.dp).clip(RoundedCornerShape(10.dp)).background(c.panel2)
                .border(1.dp, c.line, RoundedCornerShape(10.dp))
                .clickable(onClickLabel = "Bike: ${l.word}", role = Role.Button) { open = true }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Icon(Icons.Filled.DirectionsBike, l.word, Modifier.size(18.dp), tint = c.ink)
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 2.dp).size(9.dp).clip(CircleShape)
                        .background(c.panel2).padding(1.5.dp).clip(CircleShape).background(l.color),
                )
            }
            if (m.state?.reach == BikeBle.Reach.ON && batt.live && batt.pct != null) {
                Spacer(Modifier.width(6.dp))
                Text("${batt.pct}%", style = AvxType.mono, fontSize = 12.sp, color = c.ink)
            }
        }
    }
    if (open) StatusSheet(m, l) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSheet(m: BikeModel, l: StatusLook, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Avx.c.panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 18.dp).navigationBarsPadding()) { Details(m, l, onClose) }
    }
}

@Composable
private fun Details(m: BikeModel, l: StatusLook, onClose: () -> Unit) {
    val c = Avx.c
    val context = LocalContext.current
    val name = runCatching { BikeBle.bondedBike(context)?.name }.getOrNull()
    val batt = m.battery()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Bike", style = AvxType.num(20, FontWeight.Bold), color = c.ink, modifier = Modifier.weight(1f))
        Box(Modifier.size(8.dp).clip(CircleShape).background(l.color))
        Spacer(Modifier.width(6.dp))
        Text(l.word, fontSize = 13.sp, color = l.color, fontWeight = FontWeight.SemiBold)
    }
    Text(name ?: "No paired bike", fontSize = 13.sp, color = c.ink2)
    Spacer(Modifier.height(10.dp))
    @Composable
    fun line(k: String, v: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, fontSize = 13.sp, color = c.ink2, modifier = Modifier.weight(1f))
        Text(v, fontSize = 13.sp, color = c.ink)
    }
    line("Last seen", m.prefs.lastLiveAt.takeIf { it > 0 }?.let { Units.dateTime(it) } ?: "—")
    line("Last check", m.prefs.lastBikeSyncAt.takeIf { it > 0 }?.let { Units.dateTime(it) } ?: "—")
    line("Result", m.prefs.lastBikeResult.removePrefix("bike: ").ifBlank { "—" })
    line("Battery", batt.pct?.let { "$it%" } ?: "—")
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(shape = AvxButtonShape, onClick = { m.onSyncTap(); onClose() }, enabled = !m.isSyncing) {
            Icon(Icons.Filled.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Sync now")
        }
        // Same as Home's Power key: asks first, and needs the bike nearby.
        val on = m.state?.reach == BikeBle.Reach.ON
        OutlinedButton(shape = AvxButtonShape, onClick = { m.onPowerTap(); onClose() }, enabled = m.state != null && m.state?.reach != BikeBle.Reach.AWAY && m.busy == null) {
            Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (on) "Power off" else "Power on")
        }
    }
}
