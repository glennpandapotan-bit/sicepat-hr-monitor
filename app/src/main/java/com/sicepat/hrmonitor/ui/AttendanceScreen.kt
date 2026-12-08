package com.sicepat.hrmonitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.ATTENDANCE_STATUSES
import com.sicepat.hrmonitor.data.AttendanceRow
import com.sicepat.hrmonitor.data.DATE_DAY
import com.sicepat.hrmonitor.data.DATE_SHORT
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.fmt
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceScreen(vm: HrViewModel) {
    val att by vm.attendance.collectAsState()
    val state by vm.attState.collectAsState()

    val days = remember(att) { att.keys.sorted() }
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) } // null = semua hari
    val day: LocalDate? = selectedDay?.let { LocalDate.parse(it) } ?: days.lastOrNull()
    var allDays by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var region by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<AttendanceRow?>(null) }

    val base: List<AttendanceRow> = remember(att, day, allDays) {
        if (allDays) days.flatMap { att[it].orEmpty() } else day?.let { att[it] }.orEmpty()
    }
    val regions = remember(base) { base.map { it.region }.filter { it.isNotBlank() }.distinct().sorted() }
    val byRegion = remember(base, region) { if (region == null) base else base.filter { it.region == region } }
    val counts = remember(byRegion) { byRegion.groupingBy { it.status }.eachCount() }
    val shown = remember(byRegion, status, query) {
        val q = query.trim().lowercase()
        byRegion.filter { (status == null || it.status == status) && (q.isEmpty() || it.searchText.contains(q)) }
            .sortedWith(compareBy({ ATTENDANCE_STATUSES.indexOf(it.status).let { i -> if (i < 0) 99 else i } }, { it.name }))
    }

    Column(Modifier.fillMaxSize()) {
        SectionStatus(state) { vm.refresh("attendance") }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(
                    updatedLabel(state.updatedAt) + " · data sejak ${HrViewModel.ATTENDANCE_START.format(DATE_SHORT)}",
                    style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (days.isEmpty()) {
                item { EmptyState(if (state.loading) "Memuat kehadiran ${state.progress ?: ""}…" else "Belum ada data kehadiran") }
                return@LazyColumn
            }
            // pilih tanggal
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Semua hari", allDays) { allDays = true }
                    days.reversed().forEach { d ->
                        Chip(d.format(DATE_SHORT), !allDays && d == day) { allDays = false; selectedDay = d.toString() }
                    }
                }
            }
            // grafik tren
            item {
                SectionCard("Tren kehadiran") {
                    StackedBars(
                        labels = days.map { it.dayOfMonth.toString() },
                        stacks = days.map { d ->
                            val c = att[d].orEmpty().filter { region == null || it.region == region }.groupingBy { it.status }.eachCount()
                            ATTENDANCE_STATUSES.map { Slice(it, c[it] ?: 0, attendanceColor(it)) }
                        },
                        selected = if (allDays) -1 else days.indexOf(day),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (allDays) "Semua hari (${days.size} hari)" else day?.format(DATE_DAY).orEmpty(),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    val slices = ATTENDANCE_STATUSES.map { Slice(it, counts[it] ?: 0, attendanceColor(it)) }.filter { it.value > 0 }
                    Legend(slices)
                }
            }
            // filter
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchField(query, { query = it }, "Cari nama, no. karyawan, cabang…")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Semua (${byRegion.size.fmt()})", status == null) { status = null }
                        ATTENDANCE_STATUSES.filter { (counts[it] ?: 0) > 0 }.forEach { s ->
                            Chip("$s (${(counts[s] ?: 0).fmt()})", status == s, attendanceColor(s)) { status = if (status == s) null else s }
                        }
                    }
                    if (regions.size > 1) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("Semua region", region == null) { region = null }
                            regions.forEach { r -> Chip(r, region == r) { region = if (region == r) null else r } }
                        }
                    }
                }
            }
            item {
                Text("${shown.size.fmt()} baris", style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(horizontal = 4.dp))
            }
            items(shown.take(500)) { r ->
                AttendanceItem(r, showDate = allDays) { detail = r }
            }
            if (shown.size > 500) item {
                Text("Menampilkan 500 dari ${shown.size.fmt()} baris. Persempit dengan pencarian atau filter.",
                    style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(8.dp))
            }
        }
    }

    detail?.let { r ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            val history = remember(att, r) {
                days.mapNotNull { d -> att[d]?.firstOrNull { it.employeeNo == r.employeeNo && it.name == r.name } }
            }
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
                item {
                    Text(r.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(r.employeeNo, color = Muted)
                    Spacer(Modifier.height(12.dp))
                    r.cols.zip(r.values).forEach { (k, v) -> InfoRow(k, v) }
                    Spacer(Modifier.height(16.dp))
                    Text("Riwayat kehadiran", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                }
                items(history) { h ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(h.date.format(DATE_DAY), modifier = Modifier.weight(1f))
                        Badge(h.status, attendanceColor(h.status))
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun AttendanceItem(r: AttendanceRow, showDate: Boolean, onClick: () -> Unit) {
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.name.ifBlank { r.employeeNo }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(r.employeeNo, r.position).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    (if (showDate) r.date.format(DATE_SHORT) + " · " else "") + r.branch,
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Badge(r.status, attendanceColor(r.status))
        }
    }
}
