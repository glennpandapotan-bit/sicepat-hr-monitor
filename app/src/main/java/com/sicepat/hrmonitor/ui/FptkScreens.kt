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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.Fptk
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.fmt
import com.sicepat.hrmonitor.data.isoToDate
import com.sicepat.hrmonitor.data.prettyKey
import com.sicepat.hrmonitor.data.str
import com.sicepat.hrmonitor.data.bool
import com.sicepat.hrmonitor.data.arr
import com.sicepat.hrmonitor.data.objects

// ------------------------------------------------------------------ daftar FPTK

@Composable
fun FptkListScreen(vm: HrViewModel, onOpen: (String) -> Unit) {
    val list by vm.fptk.collectAsState()
    val state by vm.fptkState.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }

    val statuses = remember(list) { list.groupingBy { it.status }.eachCount().entries.sortedByDescending { it.value } }
    val categories = remember(list) { list.map { it.category }.filter { it.isNotBlank() }.distinct().sorted() }
    val shown = remember(list, query, status, category) {
        val q = query.trim().lowercase()
        list.filter {
            (status == null || it.status == status) && (category == null || it.category == category) &&
                (q.isEmpty() || it.searchText.contains(q))
        }
    }

    Column(Modifier.fillMaxSize()) {
        SectionStatus(state) { vm.refresh("fptk") }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(updatedLabel(state.updatedAt), style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(horizontal = 4.dp))
                    SearchField(query, { query = it }, "Cari no. FPTK, cabang, kota, requestor…")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Semua (${list.size.fmt()})", status == null) { status = null }
                        statuses.forEach { (s, n) -> Chip("$s ($n)", status == s, fptkColor(s)) { status = if (status == s) null else s } }
                    }
                    if (categories.size > 1) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("Semua kategori", category == null) { category = null }
                            categories.forEach { c -> Chip(c, category == c) { category = if (category == c) null else c } }
                        }
                    }
                }
            }
            if (shown.isEmpty()) item { EmptyState(if (state.loading) "Memuat FPTK…" else "Tidak ada FPTK yang cocok") }
            items(shown, key = { it.fptkId.ifBlank { it.raw.str("id") } }) { f -> FptkCard(f) { onOpen(f.fptkId) } }
        }
    }
}

@Composable
fun FptkCard(f: Fptk, onClick: () -> Unit) {
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.fptkId, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (f.expired) { Badge("Lewat end date", Muted); Spacer(Modifier.width(4.dp)) }
            Badge(f.status, fptkColor(f.status))
        }
        Spacer(Modifier.height(4.dp))
        Text(f.branch, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${f.category} · ${isoToDate(f.start)} – ${isoToDate(f.end)}",
            style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProgressBar(f.inputted, f.quota, if (f.inputted >= f.quota) Ok else Warn, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text("${f.inputted}/${f.quota} karyawan", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

// ------------------------------------------------------------------ detail FPTK

@Composable
fun FptkDetailScreen(vm: HrViewModel, fptkId: String, onInput: (String) -> Unit, onEmployee: (String) -> Unit) {
    val list by vm.fptk.collectAsState()
    val f = list.firstOrNull { it.fptkId == fptkId }
    if (f == null) { EmptyState("FPTK tidak ditemukan"); return }
    var shareText by remember { mutableStateOf<String?>(null) }
    var waMsgs by remember { mutableStateOf<List<com.sicepat.hrmonitor.data.WelcomeMsg>>(emptyList()) }
    shareText?.let { t -> ShareTextDialog("Format karyawan", t) { shareText = null } }
    if (shareText == null) waMsgs.firstOrNull()?.let { m ->
        WhatsAppTextDialog("Kirim ke ${m.name}", m.phone, m.text) { waMsgs = waMsgs.drop(1) }
    }

    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.fptkId, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Badge(f.status, fptkColor(f.status))
                }
                Spacer(Modifier.height(4.dp))
                Text(f.branch, style = MaterialTheme.typography.bodyLarge)
                Text(listOf(f.city, f.province).filter { it.isNotBlank() }.joinToString(", "), color = Muted)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Kuota", f.quota.fmt(), modifier = Modifier.weight(1f))
                    StatTile("Di-input", f.inputted.fmt(), if (f.inputted >= f.quota) Ok else Warn, Modifier.weight(1f))
                    StatTile("Disubmit", f.submitted.fmt(), modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { onInput(f.fptkId) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PersonAdd, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Input karyawan")
                }
            }
        }
        item {
            SectionCard("Informasi") {
                InfoRow("Kategori", f.category)
                InfoRow("Periode", "${isoToDate(f.start)} – ${isoToDate(f.end)}")
                InfoRow("Status input", f.inputStatus)
                InfoRow("Validasi", f.validationStatus)
                InfoRow("Requestor", f.requestedBy)
                InfoRow("Dibuat", isoToDate(f.createdAt))
                InfoRow("Diubah oleh", f.raw.str("updated_by.name"))
                InfoRow("Catatan Ops", f.notesOps)
                InfoRow("Catatan HRD", f.notesHrd)
                InfoRow("Catatan admin cabang", f.raw.str("notes_branch_admin"))
                InfoRow("Alamat cabang", f.raw.str("branch.address"))
            }
        }
        if (f.positions.isNotEmpty()) item {
            SectionCard("Posisi (${f.positions.size})") {
                f.positions.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text(p.str("position.name").ifBlank { p.str("name") }.ifBlank { p.str("position_name") }, fontWeight = FontWeight.SemiBold)
                    p.keys().asSequence().filter { k -> p.opt(k) !is org.json.JSONObject && p.opt(k) !is org.json.JSONArray }
                        .forEach { k -> InfoRow(prettyKey(k), p.str(k)) }
                }
            }
        }
        val resign = f.raw.arr("employees_resign").objects()
        val dropped = f.raw.arr("employees_dropped").objects()
        if (resign.isNotEmpty() || dropped.isNotEmpty()) item {
            SectionCard("Karyawan resign / perlu diganti (${resign.size + dropped.size})") {
                (resign.map { it to "Resign" } + dropped.map { it to "Dropped" }).forEachIndexed { i, (e, kind) ->
                    if (i > 0) HorizontalDivider()
                    Column(Modifier.fillMaxWidth().clickable { onEmployee(e.str("id")) }.padding(vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.str("name"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Badge(kind, Bad)
                        }
                        Text(listOf(e.str("nik"), e.str("position.name")).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = Muted)
                        val extra = listOfNotNull(
                            e.str("resign_date").takeIf { it.isNotBlank() }?.let { "Resign: ${isoToDate(it).takeIf { d -> d != "-" } ?: it}" },
                            e.str("phone_number").takeIf { it.isNotBlank() }?.let { "HP: $it" },
                            e.str("replace_by_name").takeIf { it.isNotBlank() }?.let { "Diganti oleh: $it" }
                                ?: "Belum ada pengganti",
                        )
                        Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
            }
        }
        item {
            SectionCard(
                "Karyawan di FPTK ini (${f.employees.size})",
                action = if (f.employees.isNotEmpty()) "Format semua" else null,
                onAction = { shareText = com.sicepat.hrmonitor.data.formatEmployees(f, f.employees) },
            ) {
                if (f.employees.isEmpty()) Text("Belum ada karyawan di-input", color = Muted)
                f.employees.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable { onEmployee(e.str("id")) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.str("name"), fontWeight = FontWeight.SemiBold)
                            Text(listOf(e.str("nik"), e.str("position.name")).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = Muted)
                            e.str("replace_for_name").takeIf { it.isNotBlank() }?.let {
                                Text("Pengganti untuk: $it (${e.str("replace_for")})", style = MaterialTheme.typography.bodySmall, color = Info)
                            }
                        }
                        val st = e.str("status_employee").ifBlank { if (e.bool("is_registered_sunfish")) "REGISTERED" else "BELUM SUNFISH" }
                        Badge(st, if (e.bool("is_registered_sunfish")) Ok else Warn)
                        androidx.compose.material3.IconButton(onClick = { shareText = com.sicepat.hrmonitor.data.formatEmployees(f, listOf(e)); waMsgs = com.sicepat.hrmonitor.data.formatWelcome(f, listOf(e)) }) {
                            Icon(androidx.compose.material.icons.Icons.Default.Share, "Format")
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Input MP

@Composable
fun InputMpScreen(vm: HrViewModel, onInput: (String) -> Unit, onOpen: (String) -> Unit) {
    val list by vm.fptk.collectAsState()
    val state by vm.fptkState.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val todo = remember(list, query) {
        val q = query.trim().lowercase()
        list.filter { it.needsInput && (q.isEmpty() || it.searchText.contains(q)) }
            .sortedWith(compareBy({ it.start }, { it.fptkId }))
    }
    val missing = remember(list) { list.filter { it.needsInput }.sumOf { it.missing } }

    Column(Modifier.fillMaxSize()) {
        SectionStatus(state) { vm.refresh("fptk") }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                SectionCard {
                    Text("Perlu input man power", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("${todo.size.fmt()} FPTK · kurang ${missing.fmt()} karyawan", color = Muted)
                    Text("Hanya FPTK berstatus Submit to OS yang belum lewat end date (status lain hanya bisa Replace).",
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Form input dibuka dari halaman resmi SiCepat (dengan verifikasi Dukcapil & unggah dokumen), " +
                            "supaya data yang masuk ke sistem HR tetap tervalidasi.",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                    )
                }
            }
            item { SearchField(query, { query = it }, "Cari FPTK atau cabang…") }
            if (todo.isEmpty()) item { EmptyState(if (state.loading) "Memuat FPTK…" else "Semua FPTK sudah terpenuhi 🎉") }
            items(todo, key = { it.fptkId }) { f ->
                SectionCard(modifier = Modifier.clickable { onOpen(f.fptkId) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.fptkId, fontWeight = FontWeight.SemiBold)
                            Text(f.branch, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Mulai ${isoToDate(f.start)} · kurang ${f.missing} orang",
                                style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        OutlinedButton(onClick = { onInput(f.fptkId) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                            Spacer(Modifier.width(4.dp))
                            Text("Input")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    ProgressBar(f.inputted, f.quota, Warn, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
