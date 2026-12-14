package com.sicepat.hrmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.KandidatApi
import com.sicepat.hrmonitor.data.KandidatSettings
import com.sicepat.hrmonitor.data.NonaktifSettings
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: KandidatSettings, nonaktif: NonaktifSettings, onDone: () -> Unit) {
    var url by remember { mutableStateOf(settings.url) }
    var token by remember { mutableStateOf(settings.token) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var picNik by remember { mutableStateOf(nonaktif.picNik) }
    var picHp by remember { mutableStateOf(nonaktif.picHp) }
    var alasan by remember { mutableStateOf(nonaktif.alasan) }
    var ket by remember { mutableStateOf(nonaktif.keterangan) }
    fun saveNonaktif() { nonaktif.picNik = picNik; nonaktif.picHp = picHp; nonaktif.alasan = alasan.ifBlank { "Replacement" }; nonaktif.keterangan = ket }
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionCard("Isi otomatis dari Form Respon") {
            Text(
                "Data kandidat diambil dari Google Sheet \"FORM RESPON SICEPAT PERISAI\" (tab Kandidat & Kandidat PTU) " +
                    "melalui Apps Script milik Anda. URL dan token hanya disimpan di HP ini.",
                style = MaterialTheme.typography.bodySmall, color = Muted,
            )
        }
        OutlinedTextField(
            value = url, onValueChange = { url = it.trim() }, singleLine = true,
            label = { Text("URL Apps Script (…/exec)") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token, onValueChange = { token = it.trim() }, singleLine = true,
            label = { Text("Token (isi SHEET_TOKEN)") }, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !testing, onClick = {
                settings.url = url; settings.token = token
                testing = true; status = "Menguji…"
                scope.launch {
                    status = try {
                        KandidatApi.search(settings, query = "zzzz-tes-koneksi")
                        "✓ Terhubung. Fitur isi otomatis siap dipakai."
                    } catch (e: Exception) { "✗ ${e.message}" }
                    testing = false
                }
            }) { Text("Uji koneksi") }
            Button(onClick = { settings.url = url; settings.token = token; saveNonaktif(); onDone() }) { Text("Simpan") }
        }
        status?.let { Text(it, fontWeight = FontWeight.SemiBold) }

        SectionCard("Form penonaktifan (isi otomatis)") {
            Text(
                "Dipakai untuk mengisi otomatis Form Penonaktifan Karyawan/Mitra. Nama PIC terisi sendiri oleh form dari NIK PIC.",
                style = MaterialTheme.typography.bodySmall, color = Muted,
            )
        }
        OutlinedTextField(
            value = picNik, onValueChange = { picNik = it.trim() }, singleLine = true,
            label = { Text("NIK PIC (pengaju)") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = picHp, onValueChange = { picHp = it.filter { c -> c.isDigit() } }, singleLine = true,
            label = { Text("Nomor HP PIC (contoh 8123…)") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
        )
        OutlinedTextField(
            value = alasan, onValueChange = { alasan = it }, singleLine = true,
            label = { Text("Alasan bawaan (harus sama dengan pilihan di form)") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ket, onValueChange = { ket = it },
            label = { Text("Keterangan lainnya") }, modifier = Modifier.fillMaxWidth(),
        )
        Text("Otomatis: Kategori Mitra Subcon · Jenis Kemitraan OS (Freelance OS untuk FPTKME/FPTKDE) · Wilayah dari provinsi cabang · Tanggal resign = kemarin",
            style = MaterialTheme.typography.bodySmall, color = Muted)
        Button(onClick = { saveNonaktif(); onDone() }, modifier = Modifier.fillMaxWidth()) { Text("Simpan pengaturan penonaktifan") }
    }
}
