package com.sicepat.hrmonitor.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.PersonRemove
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.Employee
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.flatten
import com.sicepat.hrmonitor.data.fmt
import com.sicepat.hrmonitor.data.isoToDate
import com.sicepat.hrmonitor.data.prettyKey
import com.sicepat.hrmonitor.data.str

private enum class EmpFilter(val label: String) {
    ALL("Semua"), ACTIVE("Aktif"), INACTIVE("Inactive"), NO_SUNFISH("Belum Sunfish"), REPLACEMENT("Replacement")
}

@Composable
fun EmployeeListScreen(vm: HrViewModel, onOpen: (String) -> Unit) {
    val list by vm.employees.collectAsState()
    val state by vm.empState.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(EmpFilter.ALL) }
    var position by rememberSaveable { mutableStateOf<String?>(null) }

    val positions = remember(list) {
        list.groupingBy { it.position }.eachCount().entries.filter { it.key.isNotBlank() }.sortedByDescending { it.value }.take(12)
    }
    val shown = remember(list, query, filter, position) {
        val q = query.trim().lowercase()
        list.filter { e ->
            val f = when (filter) {
                EmpFilter.ALL -> true
                EmpFilter.ACTIVE -> e.active
                EmpFilter.INACTIVE -> !e.active
                EmpFilter.NO_SUNFISH -> !e.sunfish
                EmpFilter.REPLACEMENT -> e.replacement
            }
            f && (position == null || e.position == position) && (q.isEmpty() || e.searchText.contains(q))
        }
    }

    Column(Modifier.fillMaxSize()) {
        SectionStatus(state) { vm.refresh("employees") }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(updatedLabel(state.updatedAt), style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(horizontal = 4.dp))
                    SearchField(query, { query = it }, "Cari nama, NIK, KTP, HP, cabang…")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EmpFilter.entries.forEach { f ->
                            val n = when (f) {
                                EmpFilter.ALL -> list.size
                                EmpFilter.ACTIVE -> list.count { it.active }
                                EmpFilter.INACTIVE -> list.count { !it.active }
                                EmpFilter.NO_SUNFISH -> list.count { !it.sunfish }
                                EmpFilter.REPLACEMENT -> list.count { it.replacement }
                            }
                            Chip("${f.label} (${n.fmt()})", filter == f) { filter = f }
                        }
                    }
                    if (positions.size > 1) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("Semua jabatan", position == null) { position = null }
                            positions.forEach { (p, n) -> Chip("$p ($n)", position == p) { position = if (position == p) null else p } }
                        }
                    }
                    Text("${shown.size.fmt()} karyawan", style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
            if (shown.isEmpty()) item { EmptyState(if (state.loading) "Memuat karyawan…" else "Tidak ada karyawan yang cocok") }
            items(shown.take(600)) { e -> EmployeeCard(e) { onOpen(e.raw.str("id")) } }
            if (shown.size > 600) item {
                Text("Menampilkan 600 dari ${shown.size.fmt()}. Persempit dengan pencarian.", color = Muted,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
private fun EmployeeCard(e: Employee, onClick: () -> Unit) {
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(e.nik, e.position).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.branch, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Badge(if (e.active) "Aktif" else "Inactive", if (e.active) Ok else Muted)
                if (!e.sunfish) Badge("Belum Sunfish", Bad)
            }
        }
    }
}

@Composable
fun EmployeeDetailScreen(vm: HrViewModel, id: String, onFptk: (String) -> Unit, onNonaktif: () -> Unit = {}) {
    val list by vm.employees.collectAsState()
    val fptkList by vm.fptk.collectAsState()
    // karyawan bisa dibuka dari daftar karyawan atau dari detail FPTK
    val e = list.firstOrNull { it.raw.str("id") == id }
        ?: fptkList.asSequence().flatMap { it.employees.asSequence() }.firstOrNull { it.str("id") == id }?.let { Employee(it) }
    if (e == null) { EmptyState("Karyawan tidak ditemukan"); return }
    val ctx = LocalContext.current
    val phone = e.phone.filter { it.isDigit() || it == '+' }

    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard {
                Text(e.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(listOf(e.nik, e.position).filter { it.isNotBlank() }.joinToString(" · "), color = Muted)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Badge(if (e.active) "Aktif" else "Inactive", if (e.active) Ok else Muted)
                    Badge(if (e.sunfish) "Sunfish ✓" else "Belum Sunfish", if (e.sunfish) Ok else Bad)
                    if (e.verified) Badge("Terverifikasi", Info)
                    if (e.replacement) Badge("Replacement", Purple)
                }
                if (e.active) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = {
                        // Form penonaktifan ada di halaman lain (Apps Script), jadi data disalin agar tinggal ditempel
                        val teks = listOf(e.name, e.nik, e.ktp, e.position, e.branch).filter { it.isNotBlank() }.joinToString(" · ")
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Data karyawan", teks))
                        android.widget.Toast.makeText(ctx, "Nama, NIK & cabang disalin. Tempel di form penonaktifan.", android.widget.Toast.LENGTH_LONG).show()
                        onNonaktif()
                    }) {
                        Icon(Icons.Default.PersonRemove, null); Spacer(Modifier.width(6.dp)); Text("Ajukan penonaktifan")
                    }
                }
                if (phone.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))) }) {
                            Icon(Icons.Default.Call, null); Spacer(Modifier.width(6.dp)); Text("Telepon")
                        }
                        OutlinedButton(onClick = {
                            val wa = phone.removePrefix("+").let { if (it.startsWith("0")) "62" + it.drop(1) else it }
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$wa")))
                        }) {
                            Icon(Icons.AutoMirrored.Filled.Chat, null); Spacer(Modifier.width(6.dp)); Text("WhatsApp")
                        }
                    }
                }
            }
        }
        item {
            SectionCard("Data diri") {
                InfoRow("No. KTP", e.ktp)
                InfoRow("Jenis kelamin", e.gender)
                InfoRow("Tempat, tgl lahir", listOf(e.birthPlace, e.birthDate).filter { it.isNotBlank() }.joinToString(", "))
                InfoRow("Agama", e.religion)
                InfoRow("Status nikah", e.raw.str("marital_status.status"))
                InfoRow("Alamat", e.address)
                InfoRow("Telepon", e.phone)
                InfoRow("Email", e.email)
                InfoRow("Bank", listOf(e.bank, e.bankAccount).filter { it.isNotBlank() }.joinToString(" · "))
            }
        }
        item {
            SectionCard("Penempatan") {
                InfoRow("Cabang", e.branch)
                InfoRow("Kota / Provinsi", listOf(e.city, e.province).filter { it.isNotBlank() }.joinToString(", "))
                InfoRow("Jabatan", e.position)
                InfoRow("Kode jabatan", e.positionCode)
                InfoRow("Shift", e.shift)
                InfoRow("Hubungan kerja", e.relationship)
                InfoRow("Tanggal masuk", isoToDate(e.entryDate))
                InfoRow("Tanggal resign", e.resignDate)
                InfoRow("Status", e.statusEmployee)
                InfoRow("Pengganti untuk", e.raw.str("replace_for_name"))
                InfoRow("Digantikan oleh", e.raw.str("replace_by_name"))
                if (e.fptkId.isNotBlank()) {
                    Row(Modifier.clickable { onFptk(e.fptkId) }) { InfoRow("FPTK", e.fptkId + "  ›") }
                }
            }
        }
        item {
            SectionCard("Semua data") {
                val skip = setOf("name", "nik", "ktp_number", "phone_number", "email")
                e.raw.flatten().filter { it.first !in skip }.forEachIndexed { i, (k, v) ->
                    if (i > 0) HorizontalDivider()
                    InfoRow(prettyKey(k), v)
                }
            }
        }
    }
}
