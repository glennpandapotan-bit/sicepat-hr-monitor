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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.sicepat.hrmonitor.data.CheckLevel
import com.sicepat.hrmonitor.data.CheckedDoc
import com.sicepat.hrmonitor.data.DocCheck
import com.sicepat.hrmonitor.data.DocCheckResult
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

/**
 * Antrian file yang sudah disiapkan. Saat pengguna mengetuk tombol hijau di halaman, script
 * membuka kolom unggah yang sesuai; WebView lalu meminta file ke aplikasi (onShowFileChooser)
 * dan aplikasi langsung memberikan file dari antrian — tanpa membuka galeri. Karena ketukan
 * berasal dari pengguna, website SiCepat memprosesnya sama seperti unggahan manual.
 */
class UploadQueue {
    data class Item(val label: String, val title: String, val uri: android.net.Uri)
    private val items = ArrayDeque<Item>()
    var total = 0; private set
    var done = 0; private set
    fun start(list: List<Item>) { items.clear(); items.addAll(list); total = list.size; done = 0 }
    fun peek(): Item? = items.firstOrNull()
    fun poll(): Item? = items.removeFirstOrNull()?.also { done++ }
    fun clear() { items.clear(); total = 0; done = 0 }
    val active get() = items.isNotEmpty()
}

/** Tampilkan / perbarui tombol hijau "Unggah …" di halaman (atau hapus jika label null). */
fun uploadButtonJs(label: String?, text: String) = """
(function(label, text){
  var old = document.getElementById('hr-up-btn'); if (old) old.remove();
  if (!label) {
    if (text) {
      var n = document.createElement('div'); n.id = 'hr-up-btn'; n.textContent = text;
      n.style.cssText = 'position:fixed;left:12px;right:12px;bottom:90px;z-index:99999;padding:14px;border-radius:12px;background:#DCFCE7;color:#14532D;font:600 15px sans-serif;text-align:center;box-shadow:0 4px 12px rgba(0,0,0,.2)';
      document.body.appendChild(n); setTimeout(function(){ n.remove(); }, 5000);
    }
    return;
  }
  function findInput() {
    var modal = document.querySelector('.ant-modal-wrap:not([style*="display: none"]) .ant-modal') ||
                document.querySelector('.ant-drawer-open .ant-drawer-content') || document;
    var lab = function(f){ var l = f.querySelector('.ant-form-item-label'); return l ? (l.innerText || '').replace('*','').replace(/\s+/g,' ').trim().toLowerCase() : ''; };
    var items = Array.prototype.slice.call(modal.querySelectorAll('.ant-form-item')).filter(function(f){ return f.querySelector('input[type=file]'); });
    var fi;
    if (label === '__KTP__') {
      var all = Array.prototype.slice.call(modal.querySelectorAll('input[type=file]'));
      var ktpBtn = Array.prototype.slice.call(modal.querySelectorAll('button, span, div')).find(function(e){ return /upload foto ktp/i.test((e.innerText || '').trim()) && e.children.length < 3; });
      if (ktpBtn) { var c = ktpBtn.closest('.ant-upload, .ant-form-item, div'); var x = c && c.querySelector('input[type=file]'); if (x) return x; }
      fi = items.find(function(f){ return /ktp/i.test(lab(f)); }) || items.find(function(f){ return !lab(f); });
      return fi ? fi.querySelector('input[type=file]') : all[0];
    }
    fi = items.find(function(f){ return lab(f) === label.toLowerCase(); }) ||
         items.find(function(f){ return lab(f).indexOf(label.toLowerCase()) >= 0; });
    return fi && fi.querySelector('input[type=file]');
  }
  var b = document.createElement('button'); b.id = 'hr-up-btn'; b.type = 'button'; b.textContent = text;
  b.style.cssText = 'position:fixed;left:12px;right:12px;bottom:90px;z-index:99999;padding:16px;border:0;border-radius:12px;background:#16A34A;color:#fff;font:600 16px sans-serif;box-shadow:0 4px 12px rgba(0,0,0,.3)';
  b.onclick = function(ev){
    ev.preventDefault(); ev.stopPropagation();
    var input = findInput();
    if (!input) { b.style.background = '#B45309'; b.textContent = 'Kolom ' + (label === '__KTP__' ? 'KTP' : label) + ' tidak ditemukan — unggah manual'; return; }
    try { input.scrollIntoView({block: 'center'}); } catch (e) {}
    input.click();
  };
  document.body.appendChild(b);
})(${JSONObject.quote(label ?: "")} || null, ${JSONObject.quote(text)});
"""

private val DOC_NAMES = mapOf("__KTP__" to "KTP", "KARTU KELUARGA" to "Kartu Keluarga", "BUKU TABUNGAN" to "Buku Tabungan",
    "SIM" to "SIM", "IJAZAH" to "Ijazah", "SURAT PERNYATAAN SIM" to "Surat Pernyataan SIM")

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
fun FillFromResponses(webView: WebView?, settings: KandidatSettings, onOpenSettings: () -> Unit, result: JSONObject?, clearResult: () -> Unit, queue: UploadQueue) {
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

    var review by remember { mutableStateOf<List<ReviewDoc>?>(null) }

    /** Simpan foto yang dipakai ke cache lalu siapkan tombol hijau "Unggah …". */
    fun prepareUpload(k: Kandidat, docs: List<ReviewDoc>) {
        val w = webView ?: return
        val ctx = w.context
        val report = mutableListOf<String>()
        val ready = mutableListOf<UploadQueue.Item>()
        val dir = java.io.File(ctx.cacheDir, "uploads").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        docs.forEach { d ->
            val doc = d.doc
            val r = d.checked.result
            if (doc == null || d.use != true) { report += "✗ ${d.title}: dilewati, unggah manual bila perlu"; return@forEach }
            try {
                val safe = (DOC_NAMES[d.label] ?: d.label).replace(Regex("[^A-Za-z0-9]+"), "_") + "_" + k.ktp + "." +
                    doc.name.substringAfterLast('.', "jpg").take(4)
                val f = java.io.File(dir, safe).apply { writeBytes(doc.bytes) }
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                ready += UploadQueue.Item(d.label, d.title, uri)
                report += "${r.icon} ${d.title}: ${r.summary}"
            } catch (e: Exception) {
                report += "✗ ${d.title}: ${e.message}"
            }
        }
        queue.start(ready)
        queue.peek()?.let { first ->
            w.evaluateJavascript(uploadButtonJs(first.label, "📎 Unggah ${first.title} (1/${queue.total})"), null)
        }
        uploadReport = report
        busy = false
    }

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
        val ctx = webView.context
        val list = mutableListOf<ReviewDoc>()
        k.documents.forEachIndexed { i, (label, field) ->
            val nice = (DOC_NAMES[label] ?: label) + if (field == "Foto KTP" && label != "__KTP__") " (foto KTP)" else ""
            progress = "Mengambil & memeriksa $nice (${i + 1}/${k.documents.size})…"
            list += try {
                val original = KandidatApi.file(settings, k.ktp, field)
                val checked = DocCheck.check(ctx, label, original, k)
                ReviewDoc(label, nice, kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { KandidatApi.shrinkImage(original) }, checked)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ReviewDoc(label, nice, null, CheckedDoc(DocCheckResult(CheckLevel.BAD, listOf("foto gagal diambil: ${e.message}")), null))
            }
        }
        progress = null
        // Semua foto ✅ → langsung lanjut; ada ⚠️/❌ → pengguna memutuskan dulu
        if (list.all { it.checked.result.level == CheckLevel.OK }) prepareUpload(k, list) else review = list
    }

    review?.let { list ->
        val k = filling ?: return@let
        DocReviewDialog(
            docs = list,
            recheck = { d, picked ->
                val ctx = webView!!.context
                val checked = DocCheck.check(ctx, d.label, picked, k)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { KandidatApi.shrinkImage(picked) } to checked
            },
            onCancel = { review = null; list.forEach { it.use = false }; prepareUpload(k, list) },
            onContinue = { review = null; prepareUpload(k, list) },
        )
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
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    text = if (r.optBoolean("noForm")) "Buka dulu form Isi Data Karyawan (Tambah/Replace)."
                    else buildString {
                        append("Terisi (${filled.size}): ${filled.joinToString(", ")}")
                        if (failed.isNotEmpty()) append("\n\nPerlu diisi manual: ${failed.joinToString(", ")}")
                        val up = uploadReport.orEmpty()
                        if (up.isNotEmpty()) append("\n\nDokumen:\n" + up.joinToString("\n"))
                        if (queue.active) append("\n\nKetuk tombol HIJAU \"Unggah …\" di halaman ${queue.total}x — setiap ketukan langsung memasukkan satu foto (tanpa membuka galeri).")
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
