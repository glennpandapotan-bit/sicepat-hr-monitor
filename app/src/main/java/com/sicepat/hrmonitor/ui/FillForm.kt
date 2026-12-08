package com.sicepat.hrmonitor.ui

import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sicepat.hrmonitor.data.Kandidat
import com.sicepat.hrmonitor.data.KandidatApi
import com.sicepat.hrmonitor.data.KandidatSettings
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Isi form "Isi Data Karyawan" di website. Hanya mengetik ke kolom-kolom form (seperti diketik
 * manual); tidak menekan Simpan/KIRIM — pengguna tetap memeriksa lalu menyimpan sendiri.
 */
private fun fillJs(data: JSONObject) = """
(async function(d){
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const res = {filled: [], failed: [], noForm: false};
  const modal = () => document.querySelector('.ant-modal-wrap:not([style*="display: none"]) .ant-modal') ||
                      document.querySelector('.ant-drawer-open .ant-drawer-content');
  if (!modal()) { res.noForm = true; HrApp.onFill(JSON.stringify(res)); return; }
  const setIn = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  const norm = s => String(s || '').replace('*', '').trim().toLowerCase();
  const item = label => Array.prototype.slice.call(modal().querySelectorAll('.ant-form-item'))
      .find(f => norm((f.querySelector('.ant-form-item-label') || {}).innerText) === label.toLowerCase());
  const closeDropdowns = () => document.body.dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));

  async function text(id, label, val) {
    if (!val) return;
    const fi = item(label);
    const el = modal().querySelector('#' + id) || (fi && fi.querySelector('input'));
    if (!el || el.disabled) { res.failed.push(label); return; }
    el.focus(); setIn.call(el, val);
    el.dispatchEvent(new Event('input', {bubbles: true})); el.dispatchEvent(new Event('change', {bubbles: true}));
    el.blur(); res.filled.push(label); await sleep(120);
  }
  async function select(label, val, alts, quiet) {
    if (!val) return false;
    const fi = item(label); if (!fi) { if (!quiet) res.failed.push(label); return false; }
    const sel = fi.querySelector('.ant-select-selector'); if (!sel) { if (!quiet) res.failed.push(label); return false; }
    sel.dispatchEvent(new MouseEvent('mousedown', {bubbles: true})); await sleep(450);
    const search = fi.querySelector('.ant-select-selection-search-input');
    if (search && !search.readOnly) {
      setIn.call(search, val); search.dispatchEvent(new Event('input', {bubbles: true})); await sleep(700);
    }
    const dd = Array.prototype.slice.call(document.querySelectorAll('.ant-select-dropdown'))
      .filter(x => !x.classList.contains('ant-select-dropdown-hidden')).pop();
    const opts = dd ? Array.prototype.slice.call(dd.querySelectorAll('.ant-select-item-option')) : [];
    const t = o => (o.getAttribute('title') || o.innerText || '').toLowerCase().trim();
    const cands = [val].concat(alts || []).map(s => String(s).toLowerCase().trim()).filter(Boolean);
    let opt = null;
    for (const c of cands) { opt = opts.find(o => t(o) === c); if (opt) break; }
    if (!opt) for (const c of cands) { opt = opts.find(o => t(o).startsWith(c + ' ') || t(o).startsWith(c + '-') || t(o).startsWith(c)); if (opt) break; }
    if (!opt) for (const c of cands) { opt = opts.find(o => t(o).indexOf(c) >= 0); if (opt) break; }
    if (opt) { opt.click(); if (!quiet) res.filled.push(label); }
    else { if (!quiet) res.failed.push(label + ' (' + val + ')'); closeDropdowns(); }
    await sleep(350);
    return !!opt;
  }
  async function date(label, raw) {
    if (!raw) return;
    const fi = item(label); const el = fi && fi.querySelector('.ant-picker input');
    if (!el) { res.failed.push(label); return; }
    let y, m, dd, mm = String(raw).trim().match(/^(\d{1,2})[-\/.](\d{1,2})[-\/.](\d{4})/);
    if (mm) { dd = mm[1]; m = mm[2]; y = mm[3]; }
    else { mm = String(raw).trim().match(/^(\d{4})[-\/.](\d{1,2})[-\/.](\d{1,2})/); if (mm) { y = mm[1]; m = mm[2]; dd = mm[3]; } }
    if (!y) { res.failed.push(label + ' (' + raw + ')'); return; }
    const p = s => String(s).padStart(2, '0');
    const ph = (el.placeholder || '').toUpperCase();
    const ymd = y + '-' + p(m) + '-' + p(dd), dmy = p(dd) + '-' + p(m) + '-' + y, dmy2 = p(dd) + '/' + p(m) + '/' + y;
    const fmts = ph.indexOf('DD') === 0 ? [dmy, dmy2, ymd] : [ymd, dmy, dmy2];
    for (const f of fmts) {
      el.focus(); el.dispatchEvent(new MouseEvent('mousedown', {bubbles: true})); el.click(); await sleep(250);
      setIn.call(el, f); el.dispatchEvent(new Event('input', {bubbles: true})); await sleep(250);
      el.dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true}));
      await sleep(300); el.blur(); closeDropdowns(); await sleep(250);
      if ((el.value || '').replace(/\D/g, '').length >= 8) { res.filled.push(label); return; }
    }
    res.failed.push(label + ' (' + raw + ')');
  }
  async function radio(label, want) {
    const fi = item(label); if (!fi) return;
    const r = Array.prototype.slice.call(fi.querySelectorAll('.ant-radio-wrapper'))
      .find(w => (w.innerText || '').trim().toLowerCase() === want.toLowerCase());
    if (r) { r.click(); res.filled.push(label); await sleep(400); } else res.failed.push(label);
  }

  await text('ktp_number', 'No KTP', d.ktp);
  await text('name', 'Nama Lengkap', d.name);
  await text('email', 'Email', d.email);
  await text('pob', 'Tempat Lahir', d.pob);
  await date('Tanggal Lahir', d.dob);
  await select('Jenis Kelamin', d.gender);
  await select('Status Pernikahan', d.marital, d.maritalAlt);
  await select('Agama', d.religion);
  await text('address', 'Alamat', d.address);
  await text('phone_number', 'Telepon', d.phone);
  if (d.hasSim) {
    await radio('Mempunyai SIM Aktif?', 'Punya');
    await select('Jenis SIM', d.simType);
    await text('sim', 'No. SIM', d.simNo);
    await date('Expired Date SIM', d.simExp);
  } else {
    await radio('Mempunyai SIM Aktif?', 'Tidak Punya');
  }
  // Bank: cocokkan dulu; jika kosong / tidak ada di daftar → "Other" dan No Rekening = norek/nama/bank
  let bankOk = false, other = false;
  if (!d.bankEmpty) bankOk = await select('Bank', d.bank, d.bankAlt, true);
  if (!bankOk) other = await select('Bank', 'Other', ['OTHER', 'OTHERS', 'Lainnya', 'Lain-lain'], true);
  if (bankOk) res.filled.push('Bank');
  else if (other) res.filled.push('Bank (Other)');
  else res.failed.push('Bank (' + (d.bank || 'kosong') + ')');
  await sleep(600);
  await text('bank_account', 'No Rekening', other ? d.bankAccountOther : d.bankAccount);
  HrApp.onFill(JSON.stringify(res));
})($data);
"""

/** Masukkan satu file ke kolom unggah form (seperti memilih file dari galeri). */
private fun uploadJs(label: String, name: String, mime: String, b64: String) = """
(function(label, name, mime, b64){
  var modal = document.querySelector('.ant-modal-wrap:not([style*="display: none"]) .ant-modal') ||
              document.querySelector('.ant-drawer-open .ant-drawer-content');
  if (!modal) return JSON.stringify({ok: false, error: 'form tertutup'});
  var lab = function(f){ var l = f.querySelector('.ant-form-item-label'); return l ? (l.innerText || '').replace('*','').trim().toLowerCase() : ''; };
  var items = Array.prototype.slice.call(modal.querySelectorAll('.ant-form-item')).filter(function(f){ return f.querySelector('input[type=file]'); });
  var fi;
  if (label === '__KTP__') fi = items.find(function(f){ return /ktp/i.test(lab(f)) || /ktp/i.test(f.innerText || ''); }) || items.find(function(f){ return !lab(f); });
  else fi = items.find(function(f){ return lab(f) === label.toLowerCase(); });
  // cadangan: label sedikit berbeda (mis. "Surat Pernyataan SIM" tanpa huruf besar / ada spasi ganda)
  if (!fi) fi = items.find(function(f){ return lab(f).replace(/\s+/g, ' ').indexOf(label.toLowerCase()) >= 0; });
  var input = fi && fi.querySelector('input[type=file]');
  if (!input) return JSON.stringify({ok: false, error: 'kolom unggah tidak ada'});
  try {
    var bin = atob(b64), arr = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
    var file = new File([arr], name, {type: mime});
    var dt = new DataTransfer(); dt.items.add(file);
    input.files = dt.files;
    input.dispatchEvent(new Event('change', {bubbles: true}));
    return JSON.stringify({ok: true});
  } catch (e) { return JSON.stringify({ok: false, error: String(e)}); }
})(${JSONObject.quote(label)}, ${JSONObject.quote(name)}, ${JSONObject.quote(mime)}, ${JSONObject.quote(b64)});
"""

private val DOC_NAMES = mapOf("__KTP__" to "KTP", "KARTU KELUARGA" to "Kartu Keluarga", "BUKU TABUNGAN" to "Buku Tabungan",
    "SIM" to "SIM", "IJAZAH" to "Ijazah", "SURAT PERNYATAAN SIM" to "Surat Pernyataan SIM")

private suspend fun WebView.evalJs(js: String): String =
    kotlinx.coroutines.suspendCancellableCoroutine { c -> evaluateJavascript(js) { c.resume(it ?: "") { } } }

private const val READ_KTP_JS = """
(function(){
  var m = document.querySelector('.ant-modal-wrap:not([style*="display: none"]) .ant-modal');
  var el = m && m.querySelector('#ktp_number');
  return JSON.stringify({form: !!m, ktp: el ? el.value : ''});
})();
"""

/** Penerima hasil dari script pengisi form. */
class FillBridge(private val onResult: (JSONObject) -> Unit, private val onKirim: () -> Unit = {}) {
    @JavascriptInterface
    fun onFill(json: String) {
        runCatching { JSONObject(json) }.getOrNull()?.let(onResult)
    }

    /** Dipanggil saat tombol KIRIM di halaman input ditekan. */
    @JavascriptInterface
    fun onKirim() = onKirim.invoke()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillFromResponses(webView: WebView?, settings: KandidatSettings, onOpenSettings: () -> Unit, result: JSONObject?, clearResult: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var askQuery by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf<List<Kandidat>>(emptyList()) }
    var chosen by remember { mutableStateOf<Kandidat?>(null) }
    var filling by remember { mutableStateOf<Kandidat?>(null) }      // kandidat yang sedang diisi
    var progress by remember { mutableStateOf<String?>(null) }
    var uploadReport by remember { mutableStateOf<List<String>?>(null) }

    fun runSearch(ktp: String?, q: String?) {
        busy = true
        scope.launch {
            try {
                val list = KandidatApi.search(settings, ktp = ktp, query = q)
                when {
                    list.isEmpty() -> message = "Tidak ditemukan di Form Respon untuk " + (ktp ?: "\"$q\"") + "."
                    list.size == 1 -> chosen = list.first()
                    else -> choices = list
                }
            } catch (e: Exception) {
                message = "Gagal mencari: ${e.message}"
            } finally { busy = false }
        }
    }

    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
        ExtendedFloatingActionButton(
            onClick = {
                if (!settings.ready) { onOpenSettings(); return@ExtendedFloatingActionButton }
                val w = webView ?: return@ExtendedFloatingActionButton
                w.evaluateJavascript(READ_KTP_JS) { raw ->
                    val j = runCatching { JSONObject(JSONObject("{\"v\":$raw}").getString("v")) }.getOrNull()
                    when {
                        j == null || !j.optBoolean("form") ->
                            message = "Buka dulu form \"Isi Data Karyawan\" (tombol Tambah atau Replace), lalu tekan tombol ini lagi."
                        j.optString("ktp").filter { it.isDigit() }.length >= 10 ->
                            runSearch(j.optString("ktp").filter { it.isDigit() }, null)
                        else -> { query = ""; askQuery = true }
                    }
                }
            },
            icon = { if (busy) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.AutoFixHigh, null) },
            text = { Text(if (busy) "Mencari…" else "Isi dari Form Respon") },
            containerColor = Brand,
            contentColor = androidx.compose.ui.graphics.Color.White,
        )
    }

    if (askQuery) AlertDialog(
        onDismissRequest = { askQuery = false },
        title = { Text("Cari kandidat") },
        text = {
            Column {
                Text("Ketik No KTP atau nama kandidat yang ada di Form Respon.", style = MaterialTheme.typography.bodySmall, color = Muted)
                Spacer(Modifier.height(8.dp))
                SearchField(query, { query = it }, "No KTP / nama")
            }
        },
        confirmButton = {
            Button(enabled = query.trim().length >= 3, onClick = {
                askQuery = false
                val digits = query.filter { it.isDigit() }
                if (digits.length == 16) runSearch(digits, null) else runSearch(null, query.trim())
            }) { Text("Cari") }
        },
        dismissButton = { TextButton(onClick = { askQuery = false }) { Text("Batal") } },
    )

    if (choices.isNotEmpty()) ModalBottomSheet(onDismissRequest = { choices = emptyList() }) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item { Text("Pilih kandidat (${choices.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(choices) { k ->
                Column(Modifier.fillMaxWidth().clickable { chosen = k; choices = emptyList() }.padding(vertical = 10.dp)) {
                    Text(k.name, fontWeight = FontWeight.SemiBold)
                    Text("${k.ktp} · ${k.position} · ${k.area}", style = MaterialTheme.typography.bodySmall, color = Muted)
                    Text("Daftar: ${k.timestamp} (${k.sheet})", style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                HorizontalDivider()
            }
        }
    }

    chosen?.let { k ->
        ModalBottomSheet(onDismissRequest = { chosen = null }) {
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
                item {
                    Text(k.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Dari ${k.sheet} · ${k.timestamp}", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    InfoRow("No KTP", k.ktp)
                    InfoRow("Email", k.email)
                    InfoRow("Tempat, tgl lahir", "${k.pob}, ${k.dob}")
                    InfoRow("Jenis kelamin", k.gender)
                    InfoRow("Status nikah", k.maritalRaw)
                    InfoRow("Agama", k.religion)
                    InfoRow("Alamat (KTP)", k.address)
                    InfoRow("Telepon", k.phone)
                    InfoRow("SIM", if (k.hasSim) listOf(k.simTypeRaw, k.simNo, k.simExp).filter { it.isNotBlank() }.joinToString(" · ")
                        else "Tidak Punya (Surat Pernyataan SIM diisi foto KTP)")
                    InfoRow("Bank", "${k.bankRaw} · ${k.bankAccount} · a.n. ${k.bankOwner}")
                    Spacer(Modifier.height(12.dp))
                    val docs = k.documents.map { (l, f) -> (DOC_NAMES[l] ?: l) + if (f == "Foto KTP" && l != "__KTP__") " (pakai foto KTP)" else "" }
                    Text(
                        if (docs.isEmpty()) "Tidak ada foto dokumen di Form Respon — unggah manual di form."
                        else "Foto yang ikut diunggah: ${docs.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { chosen = null }, modifier = Modifier.weight(1f)) { Text("Batal") }
                        Button(onClick = {
                            chosen = null
                            busy = true
                            filling = k
                            uploadReport = null
                            progress = "Mengisi kolom…"
                            webView?.evaluateJavascript(fillJs(k.toFillJson()), null)
                        }, modifier = Modifier.weight(1f)) { Text("Isi form") }
                    }
                }
            }
        }
    }

    // Setelah kolom teks terisi → unggah foto dokumen satu per satu
    androidx.compose.runtime.LaunchedEffect(result) {
        val k = filling
        if (result == null) return@LaunchedEffect
        if (result.optBoolean("noForm") || k == null || k.documents.isEmpty() || webView == null) {
            busy = false; progress = null; uploadReport = emptyList(); return@LaunchedEffect
        }
        val report = mutableListOf<String>()
        k.documents.forEachIndexed { i, (label, field) ->
            val nice = (DOC_NAMES[label] ?: label) + if (field == "Foto KTP" && label != "__KTP__") " (foto KTP)" else ""
            progress = "Mengunggah $nice (${i + 1}/${k.documents.size})…"
            try {
                val doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    KandidatApi.shrinkImage(KandidatApi.file(settings, k.ktp, field))
                }
                val b64 = android.util.Base64.encodeToString(doc.bytes, android.util.Base64.NO_WRAP)
                val raw = webView.evalJs(uploadJs(label, doc.name, doc.mime, b64))
                val r = runCatching { JSONObject(JSONObject("{\"v\":$raw}").getString("v")) }.getOrNull()
                report += if (r?.optBoolean("ok") == true) "✓ $nice (${doc.bytes.size / 1024} KB)" else "✗ $nice: ${r?.optString("error") ?: "gagal"}"
                kotlinx.coroutines.delay(800)
            } catch (e: Exception) {
                report += "✗ $nice: ${e.message}"
            }
        }
        uploadReport = report
        busy = false; progress = null
    }

    progress?.let { p ->
        AlertDialog(onDismissRequest = {}, confirmButton = {},
            title = { Text("Mengisi form…") },
            text = { Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.width(24.dp).height(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(12.dp)); Text(p)
            } })
    }

    if (uploadReport != null) result?.let { r ->
        val filled = r.optJSONArray("filled")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val failed = r.optJSONArray("failed")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        AlertDialog(
            onDismissRequest = { uploadReport = null; filling = null; clearResult() },
            title = { Text(if (r.optBoolean("noForm")) "Form belum terbuka" else "Form terisi") },
            text = {
                Text(
                    if (r.optBoolean("noForm")) "Buka dulu form Isi Data Karyawan (Tambah/Replace)."
                    else buildString {
                        append("Terisi (${filled.size}): ${filled.joinToString(", ")}")
                        if (failed.isNotEmpty()) append("\n\nPerlu diisi manual: ${failed.joinToString(", ")}")
                        val up = uploadReport.orEmpty()
                        if (up.isNotEmpty()) append("\n\nDokumen:\n" + up.joinToString("\n"))
                        append("\n\nPeriksa kembali isi & foto, lengkapi yang kurang, lalu simpan.")
                    }
                )
            },
            confirmButton = { TextButton(onClick = { uploadReport = null; filling = null; clearResult() }) { Text("OK") } },
        )
    }

    message?.let { m ->
        AlertDialog(onDismissRequest = { message = null }, text = { Text(m) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } })
    }
}
