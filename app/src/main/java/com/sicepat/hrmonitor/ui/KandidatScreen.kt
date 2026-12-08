package com.sicepat.hrmonitor.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.KandidatRow
import com.sicepat.hrmonitor.data.fmt
import com.sicepat.hrmonitor.data.todayWib
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Period(val label: String, val days: Long?) {
    ALL("Semua", null), TODAY("Hari ini", 0), D7("7 hari", 6), D30("30 hari", 29)
}

private enum class Status(val label: String) { ALL("Semua status"), NEW("Belum jadi karyawan"), JOINED("Sudah karyawan") }

private val TIME_FMT = DateTimeFormatter.ofPattern("d MMM yyyy, HH.mm", Locale("id", "ID"))

fun copyText(ctx: Context, label: String, text: String, toast: String = "Disalin") {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(ctx, toast, Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KandidatScreen(vm: HrViewModel, onOpenSettings: () -> Unit) {
    val list by vm.kandidat.collectAsState()
    val state by vm.kandidatState.collectAsState()
    val employees by vm.employees.collectAsState()
    val ctx = LocalContext.current

    var query by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    var position by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf(Status.ALL) }
    var detail by remember { mutableStateOf<KandidatRow?>(null) }

    val employeeKtp = remember(employees) { employees.map { it.ktp.filter { c -> c.isDigit() } }.filter { it.isNotEmpty() }.toHashSet() }
    val sheets = remember(list) { list.map { it.sheet }.distinct() }
    val positions = remember(list) { list.groupingBy { it.position }.eachCount().filterKeys { it.isNotBlank() }.entries.sortedByDescending { it.value }.take(10) }
    val sources = remember(list) { list.groupingBy { it.source }.eachCount().filterKeys { it.isNotBlank() }.entries.sortedByDescending { it.value }.take(10) }

    val shown = remember(list, query, period, sheet, position, source, status, employeeKtp) {
        val q = query.trim().lowercase()
        val from = period.days?.let { todayWib().minusDays(it).atStartOfDay() }
        list.filter { k ->
            (q.isEmpty() || k.searchText.contains(q)) &&
                (from == null || (k.time != null && !k.time.isBefore(from))) &&
                (sheet == null || k.sheet == sheet) &&
                (position == null || k.position == position) &&
                (source == null || k.source == source) &&
                when (status) {
                    Status.ALL -> true
                    Status.NEW -> k.ktp !in employeeKtp
                    Status.JOINED -> k.ktp in employeeKtp
                }
        }
    }

    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        SectionStatus(state) { vm.refreshKandidat() }
        if (!vm.kandidatSettings.ready) {
            SectionCard(modifier = Modifier.padding(12.dp)) {
                Text("Database kandidat mengambil data dari Google Sheet Form Respon lewat Apps Script.", color = Muted)
                Spacer(Modifier.height(8.dp))
                Button(onClick = onOpenSettings) { Text("Atur URL & token") }
            }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(updatedLabel(state.updatedAt) + " · ${list.size.fmt()} kandidat (Kandidat + Kandidat PTU)",
                        style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
                    SearchField(query, { query = it }, "Cari nama, KTP, HP, area, rekruter…")
                    FilterRow { Period.entries.forEach { p -> Chip(p.label, period == p) { period = p } } }
                    FilterRow { Status.entries.forEach { s -> Chip(s.label, status == s) { status = s } } }
                    if (sheets.size > 1) FilterRow {
                        Chip("Semua sumber data", sheet == null) { sheet = null }
                        sheets.forEach { s -> Chip(s, sheet == s) { sheet = if (sheet == s) null else s } }
                    }
                    if (positions.size > 1) FilterRow {
                        Chip("Semua posisi", position == null) { position = null }
                        positions.forEach { (p, n) -> Chip("$p ($n)", position == p) { position = if (position == p) null else p } }
                    }
                    if (sources.size > 1) FilterRow {
                        Chip("Semua sumber info", source == null) { source = null }
                        sources.forEach { (p, n) -> Chip("$p ($n)", source == p) { source = if (source == p) null else p } }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${shown.size.fmt()} kandidat", style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                        OutlinedButton(enabled = shown.isNotEmpty(), onClick = {
                            val ktps = shown.map { it.ktp }.filter { it.isNotEmpty() }.distinct()
                            copyText(ctx, "KTP", ktps.joinToString("\n"), "${ktps.size} KTP disalin")
                        }) {
                            Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Salin semua KTP")
                        }
                    }
                }
            }
            if (shown.isEmpty()) item {
                EmptyState(if (state.loading) "Memuat data kandidat…" else if (list.isEmpty()) "Belum ada data" else "Tidak ada kandidat yang cocok")
            }
            items(shown.take(800)) { k -> KandidatCard(k, k.ktp in employeeKtp, onCopy = { copyText(ctx, "KTP", k.ktp, "KTP ${k.ktp} disalin") }) { detail = k } }
            if (shown.size > 800) item {
                Text("Menampilkan 800 dari ${shown.size.fmt()}. Persempit dengan filter/pencarian. \"Salin semua KTP\" tetap menyalin semuanya.",
                    style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(8.dp))
            }
        }
    }

    detail?.let { k ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
                item {
                    Text(k.name.ifBlank { "(tanpa nama)" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${k.sheet} · ${k.time?.format(TIME_FMT) ?: k.timestampRaw}", color = Muted, style = MaterialTheme.typography.bodySmall)
                    if (k.ktp in employeeKtp) { Spacer(Modifier.height(6.dp)); Badge("Sudah jadi karyawan OS", Ok) }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { copyText(ctx, "KTP", k.ktp, "KTP disalin") }, enabled = k.ktp.isNotEmpty()) {
                            Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Salin KTP")
                        }
                        if (k.phone.isNotBlank()) OutlinedButton(onClick = {
                            val wa = k.phone.removePrefix("+").let { if (it.startsWith("0")) "62" + it.drop(1) else it }
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$wa")))
                        }) { Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("WhatsApp") }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                items(listOf(
                    "NIK KTP", "Nama lengkap", "Posisi", "Area Penempatan 1", "Area Penempatan 2", "Area Penempatan 3",
                    "Nomor whatsapp", "Email", "Tanggal lahir", "Jenis kelamin", "Kota", "Tipe Sim", "Bank",
                    "Pendidikan terakhir", "Sumber Informasi", "Nama Tim Persada", "Platform", "Timestamp",
                )) { c ->
                    val v = k.v(c)
                    if (v.isNotBlank()) Row(Modifier.fillMaxWidth().clickable { copyText(ctx, c, v, "$c disalin") }) {
                        InfoRow(c, v)
                    }
                }
                item {
                    Text("Ketuk baris untuk menyalin nilainya.", style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun FilterRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun KandidatCard(k: KandidatRow, joined: Boolean, onCopy: () -> Unit, onClick: () -> Unit) {
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(k.name.ifBlank { "(tanpa nama)" }, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (joined) { Spacer(Modifier.width(6.dp)); Badge("Karyawan", Ok) }
                }
                Text(k.ktp.ifBlank { "KTP kosong" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                Text(listOf(k.position, k.area1).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(k.time?.format(TIME_FMT) ?: k.timestampRaw.takeIf { it.isNotBlank() }, k.sheet).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1)
            }
            IconButton(onClick = onCopy, enabled = k.ktp.isNotEmpty()) { Icon(Icons.Default.ContentCopy, "Salin KTP", tint = Brand) }
        }
    }
}
