package com.sicepat.hrmonitor.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sicepat.hrmonitor.data.CheckLevel
import com.sicepat.hrmonitor.data.CheckedDoc
import com.sicepat.hrmonitor.data.DocFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Satu lampiran beserta hasil ceknya. [doc] null = foto gagal diambil dari Form Respon. */
class ReviewDoc(val label: String, val title: String, doc: DocFile?, checked: CheckedDoc) {
    var doc by mutableStateOf(doc)
    var checked by mutableStateOf(checked)
    /** null = belum dipilih. Foto ✅ dan ⚠️ dipakai kecuali dilewati; foto ❌ harus diputuskan pengguna. */
    var use by mutableStateOf(if (checked.result.level == CheckLevel.BAD) null else true as Boolean?)
    var replaced by mutableStateOf(false)
}

/** Layar hasil cek foto: pakai, ganti, atau lewati tiap foto sebelum diunggah. */
@Composable
fun DocReviewDialog(docs: List<ReviewDoc>, recheck: suspend (ReviewDoc, DocFile) -> Pair<DocFile, CheckedDoc>, onCancel: () -> Unit, onContinue: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<ReviewDoc?>(null) }
    var checking by remember { mutableStateOf<ReviewDoc?>(null) }
    var zoom by remember { mutableStateOf<ReviewDoc?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val d = target; target = null
        if (uri == null || d == null) return@rememberLauncherForActivityResult
        checking = d; error = null
        scope.launch {
            try {
                val picked = withContext(Dispatchers.IO) {
                    val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("file tidak bisa dibuka")
                    DocFile(if (mime.contains("pdf")) "pilihan.pdf" else if (mime.contains("png")) "pilihan.png" else "pilihan.jpg", mime, bytes)
                }
                val (doc, result) = recheck(d, picked)
                d.doc = doc; d.checked = result; d.replaced = true
                d.use = if (result.result.level == CheckLevel.BAD) null else true
            } catch (e: Exception) {
                error = "Gagal mengganti ${d.title}: ${e.message}"
            } finally { checking = null }
        }
    }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("Hasil cek foto", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Dicek otomatis di HP ini. Ketuk foto untuk memperbesar, lalu putuskan foto yang ditandai.",
                    style = MaterialTheme.typography.bodySmall, color = Muted)
                error?.let { Text(it, color = Color(0xFFB91C1C), style = MaterialTheme.typography.bodySmall) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    docs.forEach { d ->
                        val r = d.checked.result
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            d.checked.preview?.let { b ->
                                Image(b.asImageBitmap(), d.title, Modifier.size(84.dp).clickable { zoom = d }, contentScale = ContentScale.Crop)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("${r.icon} ${d.title}" + if (d.replaced) " (diganti)" else "", fontWeight = FontWeight.SemiBold)
                                if (checking === d) Text("Memeriksa foto baru…", style = MaterialTheme.typography.bodySmall, color = Muted)
                                else r.notes.forEach { n -> Text("• $n", style = MaterialTheme.typography.bodySmall, color = Muted) }
                                if (r.level != CheckLevel.OK) Column {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (d.doc != null) FilterChip(d.use == true, { d.use = true }, { Text("Tetap pakai") }, enabled = checking == null)
                                        FilterChip(d.use == false, { d.use = false }, { Text("Lewati") }, enabled = checking == null)
                                    }
                                    OutlinedButton(enabled = checking == null, onClick = {
                                        target = d; picker.launch(arrayOf("image/*", "application/pdf"))
                                    }) { Text("Ganti foto") }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
                Spacer(Modifier.height(8.dp))
                val undecided = docs.count { it.use == null }
                if (undecided > 0) Text("$undecided foto ❌ belum diputuskan.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB91C1C))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCancel, enabled = checking == null, modifier = Modifier.weight(1f)) { Text("Tanpa foto") }
                    Button(onClick = onContinue, enabled = undecided == 0 && checking == null, modifier = Modifier.weight(1f)) { Text("Lanjut") }
                }
            }
        }
    }

    zoom?.let { d ->
        Dialog(onDismissRequest = { zoom = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().clickable { zoom = null }, color = Color.Black) {
                d.checked.preview?.let { Image(it.asImageBitmap(), d.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
    }
}
