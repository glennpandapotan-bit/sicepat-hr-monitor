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
    onUrl: (String) -> Boolean = { false }, // kembalikan true untuk menutup
    onClose: () -> Unit,
) {
    var progress by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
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

    Column(Modifier.fillMaxSize()) {
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = Muted,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
        // Baris diagnosa: alamat yang sedang dibuka + error terakhir
        Row(
            Modifier.fillMaxWidth().background(if (problem != null) Color(0xFFFEF3C7) else Color(0xFFF4F5F7))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(
                    if (current.isBlank()) "Memulai…" else "Memuat: $current ($progress%)",
                    style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1,
                )
                problem?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFF92400E), maxLines = 3) }
            }
            TextButton(onClick = { problem = null; webView?.reload() }) { Text("Muat ulang") }
        }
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
}

/** Layar login: halaman SSO resmi. Selesai otomatis begitu masuk ke hr-external. */
@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    var done by remember { mutableStateOf(false) }
    var sawLogin by remember { mutableStateOf(false) }
    OfficialPage(
        url = SiteBridge.BASE + "/dashboard",
        note = "Login dengan akun SSO SiCepat Anda. Password hanya diketik di halaman resmi SiCepat dan tidak disimpan aplikasi.",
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
