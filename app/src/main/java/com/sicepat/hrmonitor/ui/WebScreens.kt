package com.sicepat.hrmonitor.ui

import android.annotation.SuppressLint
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
import androidx.compose.foundation.layout.Column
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
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
                        override fun doUpdateVisitedHistory(view: WebView, u: String, isReload: Boolean) {
                            if (onUrl(u)) onClose()
                        }
                        override fun onPageFinished(view: WebView, u: String) {
                            CookieManager.getInstance().flush()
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
