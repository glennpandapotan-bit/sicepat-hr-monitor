package com.sicepat.hrmonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.ATTENDANCE_STATUSES
import com.sicepat.hrmonitor.data.DATE_DAY
import com.sicepat.hrmonitor.data.DATE_SHORT
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.fmt

@Composable
fun DashboardScreen(vm: HrViewModel, openTab: (String) -> Unit) {
    val dash by vm.dashboard.collectAsState()
    val fptk by vm.fptk.collectAsState()
    val att by vm.attendance.collectAsState()
    val dState by vm.dashState.collectAsState()
    val fState by vm.fptkState.collectAsState()
    val aState by vm.attState.collectAsState()

    val fptkSlices = remember(fptk) {
        fptk.groupingBy { it.status.ifBlank { "-" } }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { Slice(it.key, it.value, fptkColor(it.key)) }
    }
    val needInput = remember(fptk) { fptk.filter { it.needsInput } }
    val days = remember(att) { att.keys.sorted() }
    val lastDay = days.lastOrNull()
    val lastRows = lastDay?.let { att[it] }.orEmpty()
    val lastSlices = remember(lastRows) {
        val c = lastRows.groupingBy { it.status }.eachCount()
        ATTENDANCE_STATUSES.map { Slice(it, c[it] ?: 0, attendanceColor(it)) }.filter { it.value > 0 } +
            c.filterKeys { it !in ATTENDANCE_STATUSES }.map { Slice(it.key, it.value, Slate) }
    }
    val topAlfa = remember(lastRows) {
        lastRows.filter { it.status.equals("Alfa", true) }.groupingBy { it.branch }.eachCount()
            .entries.sortedByDescending { it.value }.take(5)
    }

    Column(Modifier.fillMaxSize()) {
        SectionStatus(dState) { vm.refresh("dashboard") }
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(updatedLabel(dState.updatedAt), style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(horizontal = 4.dp))
            }

            val d = dash
            if (d != null && d.unregisteredSunfish > 0) item {
                Alert("${d.unregisteredSunfish.fmt()} karyawan belum terdaftar di Sunfish") { openTab("employees") }
            }
            if (needInput.isNotEmpty()) item {
                Alert("${needInput.size.fmt()} FPTK masih perlu input karyawan", Color(0xFFEFF6FF), Info) { openTab("input") }
            }

            if (d != null) item {
                SectionCard("Karyawan outsource", "Lihat", { openTab("employees") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Total karyawan", d.employeeTotal.fmt(), modifier = Modifier.weight(1f))
                        StatTile("Aktif", d.active.fmt(), Ok, Modifier.weight(1f))
                        StatTile("Inactive", d.inactive.fmt(), Muted, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Replacement", d.replacement.fmt(), modifier = Modifier.weight(1f))
                        StatTile("Request MP", d.requestManpower.fmt(), modifier = Modifier.weight(1f))
                        StatTile("Belum di-input", d.notYetInputed.fmt(), if (d.notYetInputed > 0) Warn else Muted, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Status Sunfish", style = MaterialTheme.typography.labelLarge, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    HBar("Registered", d.registeredSunfish, d.employeeTotal, Ok)
                    HBar("Unregistered", d.unregisteredSunfish, d.employeeTotal, Bad)
                }
            }

            item {
                SectionCard("FPTK (${fptk.size.fmt()})", "Lihat", { openTab("fptk") }) {
                    if (fptk.isEmpty()) {
                        Text(if (fState.loading) "Memuat FPTK…" else "Belum ada data", color = Muted)
                    } else {
                        DonutChart(fptkSlices, "FPTK")
                        Spacer(Modifier.height(12.dp))
                        val req = fptk.sumOf { it.required }
                        val inp = fptk.sumOf { it.inputted }
                        Text("Pemenuhan man power: ${inp.fmt()} dari ${req.fmt()} (${if (req > 0) inp * 100 / req else 0}%)",
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        ProgressBar(inp, req, Ok, Modifier.fillMaxWidth())
                    }
                }
            }

            item {
                SectionCard("Kehadiran", "Detail", { openTab("attendance") }) {
                    if (lastDay == null) {
                        Text(
                            if (aState.loading) "Memuat kehadiran ${aState.progress ?: ""}…" else "Belum ada data kehadiran",
                            color = Muted,
                        )
                    } else {
                        Text(lastDay.format(DATE_DAY), fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        DonutChart(lastSlices, "karyawan")
                        Spacer(Modifier.height(16.dp))
                        Text("Tren sejak ${days.first().format(DATE_SHORT)}", style = MaterialTheme.typography.labelLarge, color = Muted)
                        Spacer(Modifier.height(8.dp))
                        StackedBars(
                            labels = days.map { it.dayOfMonth.toString() },
                            stacks = days.map { day ->
                                val c = att[day].orEmpty().groupingBy { it.status }.eachCount()
                                ATTENDANCE_STATUSES.map { Slice(it, c[it] ?: 0, attendanceColor(it)) }
                            },
                        )
                        if (aState.loading) {
                            Text("Memuat ${aState.progress ?: ""}…", style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        if (topAlfa.isNotEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            Text("Cabang dengan Alfa terbanyak", style = MaterialTheme.typography.labelLarge, color = Muted)
                            Spacer(Modifier.height(4.dp))
                            val max = topAlfa.first().value
                            topAlfa.forEach { HBar(it.key.ifBlank { "-" }, it.value, max, Bad) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun Alert(text: String, bg: Color = Color(0xFFFEF3C7), fg: Color = Color(0xFF92400E), onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Warning, null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = fg, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = onClick) { Text("Lihat", color = fg) }
    }
}
