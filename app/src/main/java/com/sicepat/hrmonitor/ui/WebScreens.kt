package com.sicepat.hrmonitor.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sicepat.hrmonitor.data.SiteBridge

/** Rapikan halaman website untuk layar HP: sembunyikan menu samping & header, form layar penuh. */
private const val MOBILE_CSS_JS = """
(function(){
  if (document.getElementById('hr-mobile-css')) return;
  var css = `
    .ant-layout-sider, .ant-layout-header, .ant-layout > header, .ant-breadcrumb { display: none !important; }
    .ant-layout { margin-left: 0 !important; padding-left: 0 !important; }
    .ant-layout-content, main { margin: 0 !important; padding: 8px !important; }
    .ant-modal { width: 100vw !important; max-width: 100vw !important; top: 0 !important; margin: 0 !important; padding-bottom: 0 !important; }
    .ant-modal-content { min-height: 100vh; border-radius: 0 !important; }
    .ant-modal-body { padding: 12px !important; }
    .ant-drawer-content-wrapper { width: 100vw !important; }
    .ant-form .ant-row { flex-wrap: wrap !important; }
    .ant-form .ant-col, .ant-form-item-label, .ant-form-item-control { flex: 0 0 100% !important; max-width: 100% !important; }
    .ant-form-item-label { text-align: left !important; }
    .ant-picker, .ant-select, .ant-input-number { width: 100% !important; }
    .ant-table-wrapper { overflow-x: auto; }
    /* kolom yang menempel (Aksi, Verifikasi) menutupi nama & NIK di HP → jadikan kolom biasa yang ikut digeser */
    .ant-table-cell-fix-left, .ant-table-cell-fix-right { position: static !important; left: auto !important; right: auto !important; }
    .ant-table-cell-fix-left-last::after, .ant-table-cell-fix-right-first::after,
    .ant-table-ping-left .ant-table-cell-fix-left-last::after, .ant-table-ping-right .ant-table-cell-fix-right-first::after { display: none !important; }
  `;
  var st = document.createElement('style'); st.id = 'hr-mobile-css'; st.textContent = css;
  (document.head || document.documentElement).appendChild(st);
})();
"""

/** Halaman login SSO dibuat ringkas untuk HP: header, jarak & footer dikecilkan supaya form langsung terlihat. */
private const val SSO_COMPACT_JS = """
(function(){
  if (document.getElementById('hr-sso-css')) return;
  var css = `
    .login-img-container, .login-form .footer { display: none !important; }
    .core-layout__viewport, .grid, .login-form, .form-detail { min-height: 0 !important; height: auto !important; }
    .login-form { padding: 0 !important; }
    .login-form .header { height: auto !important; min-height: 0 !important; padding: 10px 16px !important; margin: 0 !important; }
    .login-form .header .logo { height: 22px !important; width: auto !important; }
    .form-detail { padding: 8px 16px 16px !important; margin: 0 !important; justify-content: flex-start !important; align-items: stretch !important; }
    .form-detail .form { width: 100% !important; max-width: 100% !important; padding: 0 !important; }
    .form-detail h1, .form-detail h2, .form-detail h3 { font-size: 20px !important; margin: 4px 0 2px !important; line-height: 1.2 !important; }
    .form-detail p { margin: 0 0 8px !important; font-size: 12px !important; }
    .form-detail label { margin: 8px 0 4px !important; }
    .form-detail input { min-height: 40px !important; }
    .form-detail button { margin-top: 12px !important; }
  `;
  var st = document.createElement('style'); st.id = 'hr-sso-css'; st.textContent = css;
  (document.head || document.documentElement).appendChild(st);
  // pastikan kolom yang sedang diketik tetap terlihat di atas keyboard
  document.addEventListener('focusin', function(e){
    var t = e.target; if (t && t.scrollIntoView) setTimeout(function(){ t.scrollIntoView({block:'center'}); }, 300);
  });
})();
"""

/** Beri tahu aplikasi saat tombol KIRIM ditekan (untuk membuat ringkasan karyawan baru). */
private const val KIRIM_HOOK_JS = """
(function(){
  if (window.__hrKirimHook) return; window.__hrKirimHook = 1;
  document.addEventListener('click', function(e){
    var b = e.target && e.target.closest && e.target.closest('button');
    if (b && /^\s*KIRIM\s*$/i.test(b.innerText || '')) { try { HrApp.onKirim(); } catch (x) {} }
  }, true);
})();
"""

/** Klik tombol "Tambah" sekali supaya form input karyawan langsung terbuka. */
private const val AUTO_TAMBAH_JS = """
(function(){
  if (window.__hrAutoTambah) return; window.__hrAutoTambah = 1;
  var tries = 0;
  var t = setInterval(function(){
    tries++;
    var btn = Array.prototype.slice.call(document.querySelectorAll('button'))
      .find(function(b){ return /(^|\s)Tambah(\s|$)/i.test((b.innerText || '').trim()); });
    if (btn && !btn.disabled) { clearInterval(t); btn.click(); return; }
    if (tries > 40) {
      clearInterval(t);
      var modalOpen = document.querySelector('.ant-modal-wrap:not([style*="display: none"]), .ant-drawer-open');
      if (btn && btn.disabled && !modalOpen && !document.getElementById('hr-note')) {
        var n = document.createElement('div'); n.id = 'hr-note';
        n.textContent = 'Tombol Tambah tidak aktif (kuota sudah penuh). Untuk mengganti karyawan resign, geser tabel ke kanan lalu tekan Replace.';
        n.style.cssText = 'position:fixed;left:8px;right:8px;bottom:8px;z-index:9999;background:#FEF3C7;color:#78350F;padding:12px;border-radius:10px;font:14px sans-serif;box-shadow:0 2px 8px rgba(0,0,0,.2)';
        document.body.appendChild(n);
        setTimeout(function(){ n.remove(); }, 8000);
      }
    }
  }, 250);
})();
"""

/**
 * Halaman resmi SiCepat di dalam aplikasi. Hanya dipakai untuk:
 *  - Login SSO (password diketik di halaman resmi, tidak disimpan aplikasi)
 *  - Form input karyawan (perlu verifikasi Dukcapil & unggah dokumen)
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OfficialPage(
    url: String,
    note: String? = null,
    mobileForm: Boolean = false, // rapikan untuk HP + buka form Tambah otomatis
    kandidat: com.sicepat.hrmonitor.data.KandidatSettings? = null,
    onOpenSettings: () -> Unit = {},
    onKirim: () -> Unit = {},
    onUrl: (String) -> Boolean = { false }, // kembalikan true untuk menutup
    onClose: () -> Unit,
) {
    var progress by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var fillResult by remember { mutableStateOf<org.json.JSONObject?>(null) }
    val uploadQueue = remember { UploadQueue() }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onClose()
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        // Satu baris ringkas: catatan + tombol muat ulang. Detail alamat/error hanya muncul jika ada masalah.
        Row(
            Modifier.fillMaxWidth().background(if (problem != null) Color(0xFFFEF3C7) else Color(0xFFF4F5F7))
                .padding(start = 12.dp, end = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
                if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 2)
                problem?.let {
                    Text("$it · $current", style = MaterialTheme.typography.labelSmall, color = Color(0xFF92400E), maxLines = 3)
                }
            }
            TextButton(
                onClick = { problem = null; webView?.reload() },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                modifier = Modifier.height(32.dp),
            ) { Text("Muat ulang", style = MaterialTheme.typography.labelSmall) }
        }
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    // Penting: tanpa ukuran MATCH_PARENT, WebView di Compose bisa setinggi 0 (halaman tampak putih)
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    if (mobileForm) addJavascriptInterface(
                        FillBridge(onResult = { r -> post { fillResult = r } }, onKirim = { post { onKirim() } }), "HrApp",
                    )
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
                        override fun doUpdateVisitedHistory(view: WebView, u: String, isReload: Boolean) {
                            current = Uri.parse(u).let { it.host.orEmpty() + it.path.orEmpty() }
                            if (onUrl(u)) onClose()
                        }
                        override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                            if (req.isForMainFrame) problem = "Gagal membuka halaman: ${err.description} (kode ${err.errorCode})"
                        }
                        override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
                            if (req.isForMainFrame) problem = "Server membalas ${resp.statusCode} untuk ${req.url.host}${req.url.path}"
                        }
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            problem = "Mesin WebView berhenti. Tutup lalu buka lagi aplikasi."
                            return true
                        }
                        override fun onPageFinished(view: WebView, u: String) {
                            CookieManager.getInstance().flush()
                            if (Uri.parse(u).host.orEmpty().contains("sso.sicepat.com")) view.evaluateJavascript(SSO_COMPACT_JS, null)
                            if (mobileForm && Uri.parse(u).host == "hr-external.sicepat.com") {
                                view.evaluateJavascript(MOBILE_CSS_JS, null)
                                if (Uri.parse(u).path.orEmpty().startsWith("/fptk/input-employees")) {
                                    view.evaluateJavascript(AUTO_TAMBAH_JS, null)
                                    view.evaluateJavascript(KIRIM_HOOK_JS, null)
                                }
                            }
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            progress = newProgress
                            view.url?.let { u -> current = Uri.parse(u).let { it.host.orEmpty() + it.path.orEmpty() } }
                        }
                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR && problem == null) {
                                problem = "Error script: " + m.message().take(160)
                            }
                            return true
                        }
                        override fun onShowFileChooser(
                            view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
                        ): Boolean {
                            // Ada foto yang sudah disiapkan → langsung berikan tanpa membuka galeri
                            uploadQueue.poll()?.let { item ->
                                callback.onReceiveValue(arrayOf(item.uri))
                                view.postDelayed({
                                    val next = uploadQueue.peek()
                                    view.evaluateJavascript(
                                        if (next != null) uploadButtonJs(next.label, "📎 Unggah ${next.title} (${uploadQueue.done + 1}/${uploadQueue.total})")
                                        else uploadButtonJs(null, "✓ ${uploadQueue.total} foto dimasukkan. Periksa lampiran, lalu simpan."),
                                        null,
                                    )
                                }, 600)
                                return true
                            }
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            return runCatching { picker.launch(params.createIntent()); true }.getOrElse { fileCallback = null; false }
                        }
                    }
                    loadUrl(url)
                    webView = this
                }
            },
            onRelease = { it.destroy() },
        )
    }
    if (mobileForm && kandidat != null) {
        androidx.compose.foundation.layout.Box(Modifier.align(Alignment.BottomEnd)) {
            FillFromResponses(webView, kandidat, onOpenSettings, fillResult, { fillResult = null }, uploadQueue)
        }
    }
    }
}

/** Layar login: halaman SSO resmi. Selesai otomatis begitu masuk ke hr-external. */
@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    var done by remember { mutableStateOf(false) }
    var sawLogin by remember { mutableStateOf(false) }
    OfficialPage(
        url = SiteBridge.BASE + "/dashboard",
        note = "Login SSO SiCepat · password tidak disimpan aplikasi",
        onUrl = { u ->
            val uri = Uri.parse(u)
            val host = uri.host.orEmpty()
            val path = uri.path.orEmpty()
            if (host.contains("sso.sicepat.com") || path.startsWith("/login")) sawLogin = true
            // selesai setelah melewati halaman login dan kembali ke aplikasi HR
            val ok = sawLogin && host == "hr-external.sicepat.com" && !path.startsWith("/login") && path.length > 1
            if (ok && !done) { done = true; true } else false
        },
        onClose = { if (done) onLoggedIn() },
    )
}
