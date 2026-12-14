package com.sicepat.hrmonitor.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.KandidatSettings
import com.sicepat.hrmonitor.data.NonaktifSettings
import com.sicepat.hrmonitor.data.ResignApi
import com.sicepat.hrmonitor.data.ResignRow
import com.sicepat.hrmonitor.data.normalizeHp
import com.sicepat.hrmonitor.data.str
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate

/** Form ada di frame Apps Script (googleusercontent), skrip pengisi hanya dipasang di sana. */
private val FORM_ORIGINS = setOf("https://*.googleusercontent.com")

/**
 * Dipasang di frame form. Anda isi Wilayah, Kategori, Jenis & NIK; begitu NIK selesai diisi,
 * skrip meminta data ke aplikasi lalu mengisi No HP, Tanggal Resign, Alasan, Keterangan & data PIC.
 * Nama & Jabatan diisi oleh form itu sendiri dari NIK. Saat muncul "Berhasil!", NIK dicatat di aplikasi.
 */
private fun formScript(prefillNik: String): String = """
(function(){
  if (window.__hrNonaktif) return; window.__hrNonaktif = 1;
  var PRE_NIK = ${JSONObject.quote(prefillNik)};
  function $(id){ return document.getElementById(id); }
  function post(o){ try { HrNonaktif.postMessage(JSON.stringify(o)); } catch(e) {} }
  function setVal(el, v){
    if (!el || !v || (el.value && el.value.trim())) return false;
    var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, v);
    el.dispatchEvent(new Event('input', {bubbles:true}));
    el.dispatchEvent(new Event('change', {bubbles:true}));
    return true;
  }
  function ts(id){ var el = $(id); return el && el.tomselect; }
  function setTs(id, v, tries){
    var t = ts(id);
    if (t && v) {
      if (t.getValue()) return;
      var key = Object.keys(t.options).filter(function(k){ return k.toLowerCase() === v.toLowerCase(); })[0];
      if (key) { t.setValue(key); return; }
    }
    if ((tries || 0) < 40) setTimeout(function(){ setTs(id, v, (tries || 0) + 1); }, 500);
  }
  function note(text){
    var n = $('hr-note');
    if (!n) {
      n = document.createElement('div'); n.id = 'hr-note';
      n.style.cssText = 'position:fixed;left:8px;right:8px;bottom:8px;z-index:99999;background:#ECFDF5;color:#065F46;padding:12px 14px;border-radius:12px;font:14px/1.4 sans-serif;box-shadow:0 2px 10px rgba(0,0,0,.2)';
      n.onclick = function(){ n.remove(); };
      document.body.appendChild(n);
    }
    n.textContent = text;
    clearTimeout(window.__hrNoteT); window.__hrNoteT = setTimeout(function(){ n && n.remove(); }, 9000);
  }
  var asked = '';
  function ask(){
    var nik = ($('d1').value || '').trim();
    if (nik.length < 3 || nik === asked) return;
    asked = nik;
    post({type:'nik', nik:nik, kategori:(ts('ktgr1') && ts('ktgr1').getValue()) || ''});
  }
  HrNonaktif.onmessage = function(ev){
    var d; try { d = JSON.parse(ev.data); } catch(e) { return; }
    if (d.type !== 'fill' || ($('d1').value || '').trim() !== d.nik) return;
    var done = [];
    if (setVal($('d10'), d.hp)) done.push('No HP');
    if (setVal($('d4'), d.tanggal)) done.push('Tanggal');
    if (d.alasan) { setTs('d5', d.alasan, 0); done.push('Alasan'); }
    if (setVal($('d6'), d.ket)) done.push('Keterangan');
    if (setVal($('d7'), d.picNik)) { $('d7').dispatchEvent(new Event('blur')); done.push('PIC'); }
    setVal($('d9'), d.picHp);
    var miss = [];
    if (!d.hp && !($('d10').value || '').trim()) miss.push('No HP karyawan');
    if (!d.picNik && !($('d7').value || '').trim()) miss.push('NIK PIC (isi sekali di Pengaturan aplikasi)');
    note('✓ Diisi otomatis: ' + (done.join(', ') || '-') + '. ' +
      (miss.length ? 'Masih perlu: ' + miss.join(', ') + '. ' : '') +
      'Tinggal lampirkan dokumen, centang konfirmasi, lalu Kirim.');
  };
  var last = null, reported = false;
  function compact(){
    if ($('hr-compact')) return;
    var st = document.createElement('style'); st.id = 'hr-compact';
    st.textContent = [
      'body{padding:0!important;min-height:0!important;background:#fff!important}',
      '.form-container{max-width:100%!important;border-radius:0!important;box-shadow:none!important}',
      '.form-header{padding:8px 12px!important}',
      '.header-left{gap:8px!important}',
      '.header-icon-box{width:30px!important;height:30px!important;border-radius:8px!important}',
      '.header-icon-box i{font-size:15px!important}',
      '.header-text h4{font-size:12px!important;margin:0!important}',
      '.header-text p,.header-text small,.header-text span{display:none!important}',
      '.btn-refresh{padding:4px 8px!important;font-size:11px!important}',
      '.form-body{padding:2px 12px 14px!important}',
      '.form-label{margin-top:10px!important;margin-bottom:4px!important;font-size:12px!important}',
      '.form-control,.ts-control{padding:7px 10px!important;font-size:14px!important;min-height:0!important}',
      'textarea.form-control{height:52px!important;min-height:52px!important}',
      '.pic-wrapper{padding:8px 10px!important;margin-top:12px!important}',
      '.pic-title{font-size:13px!important}',
      '.btn-submit{padding:10px!important;margin-top:12px!important}'
    ].join('\n');
    (document.head || document.documentElement).appendChild(st);
  }
  function start(){
    if (!$('d1') || !$('btnSubmit') || !document.body) return false;
    compact();
    document.addEventListener('focusin', function(e){
      var t = e.target; if (t && t.scrollIntoView && /INPUT|TEXTAREA/.test(t.tagName)) setTimeout(function(){ t.scrollIntoView({block:'center'}); }, 350);
    });
    if (PRE_NIK && !$('d1').value) setVal($('d1'), PRE_NIK);
    document.addEventListener('focusout', function(e){ if (e.target && e.target.id === 'd1') setTimeout(ask, 50); }, true);
    $('jenis').addEventListener('change', function(){
      if (($('d1').value || '').trim()) { $('d1').dispatchEvent(new Event('blur')); asked = ''; setTimeout(ask, 50); }
    });
    $('btnSubmit').addEventListener('click', function(){
      last = { nik: ($('d1').value || '').trim(), nama: ($('d2').value || '').trim(),
               kategori: (ts('ktgr1') && ts('ktgr1').getValue()) || '' };
      reported = false;
    }, true);
    new MutationObserver(function(){
      if (reported || !last) return;
      var title = document.querySelector('.swal2-title');
      if (title && /berhasil/i.test(title.textContent || '') && document.querySelector('.swal2-icon-success')) {
        reported = true; post({type:'done', nik:last.nik, nama:last.nama, kategori:last.kategori});
      }
    }).observe(document.documentElement, {childList:true, subtree:true});
    if (PRE_NIK) note('NIK ' + PRE_NIK + ' sudah diisi. Pilih Wilayah, Kategori & Jenis Karyawan, sisanya terisi otomatis.');
    return true;
  }
  var timer = setInterval(function(){ if (start()) clearInterval(timer); }, 300);
  setTimeout(function(){ clearInterval(timer); }, 60000);
})();
"""

/** Data isian untuk NIK: dari data karyawan di aplikasi + pengaturan PIC. */
private fun fillData(vm: HrViewModel, s: NonaktifSettings, nik: String): JSONObject {
    val e = vm.employees.value.firstOrNull { it.nik.equals(nik, true) }
    val resign = e?.resignDate.orEmpty().take(10).takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }
    val tanggal = resign ?: (if (s.tanggal == "yesterday") LocalDate.now().minusDays(1) else LocalDate.now()).toString()
    val pengganti = e?.raw?.str("replace_by_name").orEmpty()
    return JSONObject()
        .put("type", "fill").put("nik", nik)
        .put("hp", normalizeHp(e?.phone.orEmpty()))
        .put("tanggal", tanggal)
        .put("alasan", s.alasan)
        .put("ket", if (pengganti.isNotBlank()) "Digantikan oleh $pengganti" else "")
        .put("picNik", s.picNik).put("picHp", s.picHp)
}

private fun isFormHost(host: String) =
    host.endsWith("google.com") || host.endsWith("googleusercontent.com") || host.endsWith("gstatic.com")

@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
@Composable
fun NonaktifFormPage(
    vm: HrViewModel,
    prefs: NonaktifSettings,
    prefillNik: String,
    onSubmitted: (String) -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val supported = remember {
        WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }
    BackHandler { val w = webView; if (w != null && w.canGoBack()) w.goBack() else onClose() }

    Column(Modifier.fillMaxSize()) {
        Text(
            if (supported) "Isi Wilayah, Kategori, Jenis & NIK · sisanya otomatis"
            else "Isi otomatis tidak tersedia: perbarui \"Android System WebView\" di Play Store.",
            style = MaterialTheme.typography.labelSmall, color = if (supported) Muted else Warn, maxLines = 1,
            modifier = Modifier.fillMaxWidth().background(Color(0xFFF4F5F7)).padding(horizontal = 12.dp, vertical = 4.dp),
        )
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                WebView(c).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    if (supported) {
                        WebViewCompat.addWebMessageListener(this, "HrNonaktif", FORM_ORIGINS) { _, message, _, _, reply ->
                            val m = runCatching { JSONObject(message.data.orEmpty()) }.getOrNull() ?: return@addWebMessageListener
                            val nik = m.optString("nik").trim()
                            when (m.optString("type")) {
                                "nik" -> if (nik.isNotBlank()) reply.postMessage(fillData(vm, prefs, nik).toString())
                                "done" -> if (nik.isNotBlank()) {
                                    prefs.addSubmitted(nik, m.optString("nama"), m.optString("kategori"))
                                    onSubmitted(nik)
                                }
                            }
                        }
                        WebViewCompat.addDocumentStartJavaScript(this, formScript(prefillNik), FORM_ORIGINS)
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            // sembunyikan bilah "This application was created by a Google Apps Script user"
                            if (Uri.parse(url).host == "script.google.com") view.evaluateJavascript(
                                "(function(){var w=document.getElementById('warning');if(w){var r=w.closest('tr');(r||w).style.display='none';}})();", null,
                            )
                        }
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val u = request.url
                            if (u.scheme == "https" && isFormHost(u.host.orEmpty())) return false
                            // Tautan WhatsApp / panduan dibuka di aplikasinya sendiri
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, u)) }
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                        override fun onShowFileChooser(
                            view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
                        ): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            return runCatching { picker.launch(params.createIntent()); true }.getOrElse { fileCallback = null; false }
                        }
                    }
                    loadUrl(FORM_NONAKTIF_URL)
                    webView = this
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

/** Monitor status penonaktifan dari tab Resign (kolom P: Done = NIK sudah nonaktif). */
@Composable
fun NonaktifStatusScreen(
    kandidat: KandidatSettings,
    settings: NonaktifSettings,
    onAjukan: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var recent by remember { mutableStateOf<List<ResignRow>>(emptyList()) }
    var mine by remember { mutableStateOf<Map<String, ResignRow>>(emptyMap()) }
    var submitted by remember { mutableStateOf(settings.submitted()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var updated by remember { mutableStateOf(0L) }

    fun load() {
        if (!kandidat.ready) return
        loading = true; error = null
        scope.launch {
            try {
                submitted = settings.submitted()
                val r = ResignApi.recent(kandidat)
                val byNik = r.groupBy { it.nik.uppercase() }.mapValues { it.value.first() }.toMutableMap()
                val missing = submitted.map { it.nik }.filter { byNik[it.uppercase()] == null }
                if (missing.isNotEmpty()) ResignApi.byNik(kandidat, missing).forEach { byNik[it.nik.uppercase()] = it }
                recent = r; mine = byNik; updated = System.currentTimeMillis()
            } catch (e: Exception) { error = e.message ?: "Gagal memuat" }
            loading = false
        }
    }
    LaunchedEffect(Unit) { load() }

    if (!kandidat.ready) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard("Status penonaktifan") {
                Text("Untuk memantau status, isi dulu URL Apps Script & token di Pengaturan (sama dengan fitur Kandidat).",
                    color = Muted)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onOpenSettings) { Text("Buka Pengaturan") }
            }
            Button(onClick = onAjukan, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.PersonRemove, null); Spacer(Modifier.width(8.dp)); Text("Ajukan penonaktifan")
            }
        }
        return
    }

    val q = query.trim().lowercase()
    val found = if (q.length >= 3) recent.filter { it.searchText.contains(q) }.take(50) else emptyList()
    val mineRows = submitted.map { it to mine[it.nik.uppercase()] }
    val doneCount = mineRows.count { it.second?.done == true }
    val waitCount = mineRows.count { it.second == null || (it.second?.done != true && it.second?.rejected != true) }
    val rejCount = mineRows.count { it.second?.rejected == true }

    LazyColumn(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Button(onClick = onAjukan, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
                Icon(Icons.Default.PersonRemove, null); Spacer(Modifier.width(8.dp)); Text("Ajukan penonaktifan")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Sudah nonaktif", doneCount.toString(), Ok, Modifier.weight(1f))
                StatTile("Menunggu", waitCount.toString(), Warn, Modifier.weight(1f))
                StatTile("Ditolak", rejCount.toString(), Bad, Modifier.weight(1f))
            }
        }
        item {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text("✗ $it", color = Bad, modifier = Modifier.padding(vertical = 4.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (updated > 0) updatedLabel(updated) else "", color = Muted,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { load() }, enabled = !loading) { Text("Muat ulang") }
            }
        }
        item {
            SectionCard("Pengajuan dari aplikasi ini (${submitted.size})") {
                if (submitted.isEmpty()) Text("Belum ada. NIK yang berhasil dikirim lewat aplikasi akan muncul di sini beserta statusnya.", color = Muted)
                mineRows.forEachIndexed { i, (p, r) ->
                    if (i > 0) HorizontalDivider()
                    ResignItem(
                        nik = p.nik, nama = r?.nama?.ifBlank { p.nama } ?: p.nama,
                        detail = listOfNotNull(r?.jenis?.ifBlank { null } ?: p.kategori.ifBlank { null }, r?.tanggalResign?.ifBlank { null }?.let { "resign $it" })
                            .joinToString(" · "),
                        row = r, notFoundText = if (loading) "Memeriksa…" else "Belum tercatat di sheet",
                        onRemove = { settings.removeSubmitted(p.nik); submitted = settings.submitted() },
                    )
                }
            }
        }
        item {
            SectionCard("Cek NIK lain") {
                SearchField(query, { query = it }, "NIK atau nama (min. 3 huruf)")
                if (q.length >= 3 && found.isEmpty() && !loading) Text("Tidak ada pengajuan ± 4 bulan terakhir yang cocok.", color = Muted,
                    modifier = Modifier.padding(top = 8.dp))
                found.forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider()
                    ResignItem(r.nik, r.nama, listOf(r.wilayah, r.jenis, "resign ${r.tanggalResign}").filter { it.isNotBlank() }.joinToString(" · "), r)
                }
            }
        }
    }
}

@Composable
private fun ResignItem(
    nik: String, nama: String, detail: String, row: ResignRow?,
    notFoundText: String = "Belum tercatat", onRemove: (() -> Unit)? = null,
) {
    val color = when { row == null -> Slate; row.done -> Ok; row.rejected -> Bad; else -> Warn }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(nama.ifBlank { nik }, fontWeight = FontWeight.SemiBold)
            Text(listOf(nik, detail).filter { it.isNotBlank() }.joinToString(" · "), color = Muted,
                style = MaterialTheme.typography.bodySmall)
            if (row != null && row.waktu.isNotBlank()) Text("Diajukan ${row.waktu}", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Badge(row?.statusLabel ?: notFoundText, color)
            if (onRemove != null && (row?.done == true || row?.rejected == true)) {
                TextButton(onClick = onRemove, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("Hapus dari daftar", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
