package com.sicepat.hrmonitor

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    companion object {
        const val BASE = "https://hr-external.sicepat.com"

        // Halaman website untuk tiap tab (dari menu sidebar)
        val PAGES = mapOf(
            R.id.nav_kehadiran to "/report-attendance",
            R.id.nav_fptk to "/fptk/list",
            R.id.nav_mp to "/input-employee/list",
        )
        val TITLES = mapOf(
            R.id.nav_dashboard to "Dashboard",
            R.id.nav_kehadiran to "Report Kehadiran",
            R.id.nav_fptk to "Daftar FPTK - OS",
            R.id.nav_mp to "Input MP / Karyawan - OS",
        )

        // Dipasang di halaman dashboard asli sebelum script website berjalan:
        // hanya menandai KAPAN permintaan data dashboard selesai (isi & token tidak dibaca).
        const val HOOK_JS = """
            (function(){
              if (window.__hrHook) return; window.__hrHook = 1;
              var mark = function(u){ if (String(u).indexOf('/hr-external/dashboard') > -1) window.__dashLoaded = Date.now(); };
              var open = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function(m, u){
                this.addEventListener('loadend', function(){ mark(u); });
                return open.apply(this, arguments);
              };
              if (window.fetch) {
                var f = window.fetch;
                window.fetch = function(i){
                  var u = (i && i.url) || i;
                  return f.apply(this, arguments).then(function(r){ mark(u); return r; });
                };
              }
            })();
        """

        // Membaca angka yang tampil di halaman dashboard asli
        const val SCRAPE_JS = """
            (function(){
              if (location.pathname.indexOf('/dashboard') !== 0) return JSON.stringify({state:'login'});
              var L = (document.body ? document.body.innerText : '').split('\n')
                        .map(function(s){return s.trim();}).filter(Boolean);
              function v(label){
                for (var i = 0; i < L.length; i++) {
                  if (L[i] !== label) continue;
                  for (var j = i + 1; j <= i + 2 && j < L.length; j++) {
                    if (/^[\d.,]+$/.test(L[j])) return parseInt(L[j].replace(/[^\d]/g,''), 10);
                  }
                }
                return null;
              }
              var d = {
                fptk_total:   v('Total FPTK'),
                submit_to_os: v('Submit To OS'),
                reject:       v('Reject'),
                confirm:      v('Confirm'),
                complete:     v('Complete'),
                request_mp:   v('Total Request Man Power'),
                join:         v('Total Karyawan Join'),
                registered:   v('Registered To Sunfish'),
                unregistered: v('Unregistered To Sunfish'),
                not_input:    v('Belum di Input'),
                replacement:  v('Total Karyawan Replacement')
              };
              if (d.join === null) return JSON.stringify({state:'wait'});
              return JSON.stringify({state:'ok', loaded: window.__dashLoaded || 0, now: Date.now(), data: d});
            })();
        """
    }

    private lateinit var webView: WebView
    private lateinit var dashView: WebView
    private lateinit var dataView: WebView
    private lateinit var nav: BottomNavigationView
    private lateinit var toolbar: MaterialToolbar
    private lateinit var progress: LinearProgressIndicator

    private val handler = Handler(Looper.getMainLooper())
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var syncingNav = false
    private var hookSupported = false

    // status pengambilan data dashboard
    private var fetchToken = 0
    private var fetchStarted = 0L
    private var lastOkAt = 0L
    private var lastSnapshot: String? = null

    // refresh otomatis dashboard
    private val prefs by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private var autoMinutes: Int
        get() = prefs.getInt("auto_refresh_min", 5)
        set(v) = prefs.edit().putInt("auto_refresh_min", v).apply()
    private var appVisible = false
    private val autoRunnable = Runnable { autoTick() }

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            fileCallback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
            fileCallback = null
        }

    @SuppressLint("SetJavaScriptEnabled")
    private fun WebView.setup() {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true          // login website disimpan di localStorage
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webview)
        dashView = findViewById(R.id.dashview)
        dataView = findViewById(R.id.dataview)
        nav = findViewById(R.id.bottom_nav)
        toolbar = findViewById(R.id.toolbar)
        progress = findViewById(R.id.progress)

        CookieManager.getInstance().setAcceptCookie(true)
        webView.setup()
        dataView.setup()

        setupToolbar()
        setupSiteWebView()
        setupDashboard()
        setupNav()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    webView.visibility == View.VISIBLE && webView.canGoBack() -> webView.goBack()
                    webView.visibility == View.VISIBLE -> nav.selectedItemId = R.id.nav_dashboard
                    else -> finish()
                }
            }
        })

        showDashboard()
        loadDashboardData()
    }

    // ================= Toolbar =================
    private fun setupToolbar() {
        toolbar.inflateMenu(R.menu.toolbar)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_refresh ->
                    if (dashView.visibility == View.VISIBLE) dashView.evaluateJavascript("refreshData()", null)
                    else webView.reload()
                R.id.action_report_fptk -> openSite("/report-fptk")
                R.id.action_report_karyawan -> openSite("/report-employees")
                R.id.action_inactive -> openSite("/inactive-employee")
                R.id.action_browser -> startActivity(
                    Intent(
                        Intent.ACTION_VIEW, Uri.parse(
                            if (webView.visibility == View.VISIBLE) webView.url ?: BASE else "$BASE/dashboard"
                        )
                    )
                )
            }
            true
        }
    }

    // ================= Bottom navigation =================
    private fun setupNav() {
        nav.setOnItemSelectedListener { item ->
            toolbar.title = TITLES[item.itemId]
            if (item.itemId == R.id.nav_dashboard) {
                showDashboard()
                // muat ulang otomatis kalau data sudah > 1 menit atau belum pernah berhasil
                if (isStale()) {
                    dashView.evaluateJavascript("refreshData()", null)
                }
            } else if (!syncingNav) {
                PAGES[item.itemId]?.let { openSite(it) }
            }
            true
        }
        nav.setOnItemReselectedListener { item ->
            if (item.itemId == R.id.nav_dashboard) dashView.evaluateJavascript("refreshData()", null)
            else PAGES[item.itemId]?.let { openSite(it) }
        }
    }

    private fun showDashboard() {
        dashView.visibility = View.VISIBLE
        webView.visibility = View.GONE
        progress.visibility = View.GONE
        toolbar.title = TITLES[R.id.nav_dashboard]
    }

    private fun openSite(path: String) {
        dashView.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.loadUrl(BASE + path)
    }

    private fun isDashboardUrl(url: String?) =
        url != null && (Uri.parse(url).path ?: "").startsWith("/dashboard")

    private fun syncBottomNav(url: String) {
        if (webView.visibility != View.VISIBLE) return
        val path = Uri.parse(url).path ?: return

        if (path.startsWith("/dashboard")) {
            // Website membuka dashboard (mis. setelah login berhasil) → pindah ke dashboard versi HP.
            // Ditunda sebentar: jika belum login, website langsung redirect ke halaman login.
            handler.postDelayed({
                if (webView.visibility == View.VISIBLE && isDashboardUrl(webView.url)) {
                    lastOkAt = 0
                    if (nav.selectedItemId == R.id.nav_dashboard) {
                        showDashboard(); dashView.evaluateJavascript("refreshData()", null)
                    } else {
                        nav.selectedItemId = R.id.nav_dashboard
                    }
                }
            }, 1500)
            return
        }

        val id = when {
            path.startsWith("/report-attendance") -> R.id.nav_kehadiran
            path.startsWith("/fptk") -> R.id.nav_fptk
            path.startsWith("/input-employee") -> R.id.nav_mp
            else -> null
        }
        if (id != null) {
            if (nav.selectedItemId != id) {
                syncingNav = true
                nav.selectedItemId = id
                syncingNav = false
            }
        } else {
            toolbar.title = when {
                path.startsWith("/report-fptk") -> "Report FPTK"
                path.startsWith("/report-employees") -> "Report Karyawan"
                path.startsWith("/inactive-employee") -> "Karyawan Inactive"
                else -> getString(R.string.app_name)
            }
        }
    }

    // ================= Dashboard versi HP =================
    @SuppressLint("SetJavaScriptEnabled")
    private fun setupDashboard() {
        dashView.settings.javaScriptEnabled = true
        dashView.settings.domStorageEnabled = true
        dashView.addJavascriptInterface(DashBridge(), "App")
        dashView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                lastSnapshot?.let { view.evaluateJavascript("render($it)", null) }
                scheduleAuto()
            }
        }
        dashView.loadUrl("file:///android_asset/dashboard.html")

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(dataView, HOOK_JS, setOf(BASE))
            hookSupported = true
        }
        dataView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val token = fetchToken
                handler.postDelayed({ poll(token, null, 0) }, 500)
            }
        }
    }

    inner class DashBridge {
        @JavascriptInterface
        fun refresh() = runOnUiThread { loadDashboardData() }

        @JavascriptInterface
        fun getAutoRefresh(): Int = autoMinutes

        @JavascriptInterface
        fun setAutoRefresh(minutes: Int) = runOnUiThread {
            autoMinutes = minutes
            scheduleAuto()
            val label = if (minutes == 0) "Refresh otomatis dimatikan" else "Refresh otomatis tiap $minutes menit"
            Toast.makeText(this@MainActivity, label, Toast.LENGTH_SHORT).show()
        }

        @JavascriptInterface
        fun openPage(path: String) = runOnUiThread { openSite(path) }

        @JavascriptInterface
        fun openTab(tab: String) = runOnUiThread {
            nav.selectedItemId = when (tab) {
                "kehadiran" -> R.id.nav_kehadiran
                "fptk" -> R.id.nav_fptk
                "mp" -> R.id.nav_mp
                else -> R.id.nav_dashboard
            }
        }
    }

    /** Data dianggap basi jika belum pernah berhasil atau sudah lewat jadwal refresh. */
    private fun isStale(): Boolean {
        val limit = if (autoMinutes > 0) autoMinutes * 60_000L else 60_000L
        return lastOkAt == 0L || SystemClock.elapsedRealtime() - lastOkAt >= limit
    }

    /** Jadwalkan refresh berikutnya: [autoMinutes] menit dari sekarang. */
    private fun scheduleAuto() {
        handler.removeCallbacks(autoRunnable)
        val min = autoMinutes
        if (min <= 0) {
            dashView.evaluateJavascript("setNext(0)", null)
            return
        }
        val delay = min * 60_000L
        handler.postDelayed(autoRunnable, delay)
        dashView.evaluateJavascript("setNext(${System.currentTimeMillis() + delay})", null)
    }

    private fun autoTick() {
        // Hanya refresh saat aplikasi terbuka & dashboard tampil (hemat kuota/baterai).
        // Kalau tidak, refresh dilakukan begitu dashboard dibuka lagi.
        if (appVisible && dashView.visibility == View.VISIBLE) {
            dashView.evaluateJavascript("refreshData()", null)
        }
        scheduleAuto()
    }

    private fun loadDashboardData() {
        fetchToken++
        fetchStarted = SystemClock.elapsedRealtime()
        dataView.stopLoading()
        dataView.loadUrl("$BASE/dashboard")
    }

    /**
     * Membaca angka dari halaman dashboard asli (dimuat tersembunyi).
     * Menunggu sampai permintaan data website selesai (atau angka stabil),
     * lalu mengirim hasilnya ke dashboard versi HP.
     */
    private fun poll(token: Int, previous: String?, stableCount: Int) {
        if (token != fetchToken) return                 // sudah ada permintaan baru
        val elapsed = SystemClock.elapsedRealtime() - fetchStarted
        if (elapsed > 30_000) {
            sendToDash("""{"ok":false,"reason":"error","message":"Website tidak merespons. Periksa koneksi internet."}""")
            return
        }
        dataView.evaluateJavascript(SCRAPE_JS) { raw ->
            if (token != fetchToken) return@evaluateJavascript
            val json = runCatching { JSONObject(JSONObject("{\"v\":$raw}").getString("v")) }.getOrNull()
            when (json?.optString("state")) {
                "login" -> {
                    // redirect ke login bisa butuh waktu; pastikan dulu
                    if (elapsed > 4_000) sendToDash("""{"ok":false,"reason":"login"}""")
                    else handler.postDelayed({ poll(token, null, 0) }, 700)
                }
                "ok" -> {
                    val data = json.getJSONObject("data").toString()
                    val loaded = json.optLong("loaded")
                    val stable = if (data == previous) stableCount + 1 else 0
                    // 1) data dashboard dari server sudah diterima & ditampilkan
                    val readyByHook = hookSupported && loaded > 0 && json.optLong("now") - loaded > 400
                    // 2) tanpa hook: tunggu angka tidak berubah ±3 detik
                    val readyByStable = !hookSupported && stable >= 4 && elapsed > 3_000
                    // 3) hook terpasang tapi tidak terpicu: pakai cara stabil setelah 8 detik
                    val readyFallback = hookSupported && loaded == 0L && stable >= 4 && elapsed > 8_000
                    if (readyByHook || readyByStable || readyFallback) {
                        lastOkAt = SystemClock.elapsedRealtime()
                        sendToDash("""{"ok":true,"data":$data}""")
                        scheduleAuto()
                    } else {
                        handler.postDelayed({ poll(token, data, stable) }, 700)
                    }
                }
                else -> handler.postDelayed({ poll(token, null, 0) }, 700)
            }
        }
    }

    private fun sendToDash(payload: String) {
        lastSnapshot = payload
        dashView.evaluateJavascript("render($payload)", null)
    }

    // ================= Website asli =================
    private fun setupSiteWebView() {
        webView.addJavascriptInterface(BlobSaver(), "AndroidBlob")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val url = req.url
                // http/https tetap di aplikasi; tel:, mailto:, whatsapp:, dll. dibuka di luar
                if (url.scheme == "http" || url.scheme == "https") return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (webView.visibility == View.VISIBLE) progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.GONE
                CookieManager.getInstance().flush()
                // Catat nama file dari <a download="..."> agar hasil export punya nama yang benar
                view.evaluateJavascript(
                    "(function(){if(window.__dlHook)return;window.__dlHook=1;" +
                        "var c=HTMLAnchorElement.prototype.click;" +
                        "HTMLAnchorElement.prototype.click=function(){if(this.download)window.__dlName=this.download;return c.apply(this,arguments);};" +
                        "document.addEventListener('click',function(e){var a=e.target.closest&&e.target.closest('a[download]');if(a)window.__dlName=a.download;},true);})();",
                    null
                )
            }

            // Website berupa SPA: pindah halaman tanpa reload, jadi sinkronkan tab di sini
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                syncBottomNav(url)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (webView.visibility != View.VISIBLE) return
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            // Supaya tombol upload file (mis. dokumen karyawan) bisa dipakai
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    filePicker.launch(params.createIntent())
                    true
                } catch (e: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        // Tombol "Export Report" → simpan file ke folder Download
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (url.startsWith("blob:")) downloadBlob(url, mimeType)
            else downloadNormal(url, userAgent, contentDisposition, mimeType)
        }
    }

    private fun downloadNormal(url: String, ua: String, cd: String?, mime: String?) {
        val name = URLUtil.guessFileName(url, cd, mime)
        val req = DownloadManager.Request(Uri.parse(url)).apply {
            setMimeType(mime)
            addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url))
            addRequestHeader("User-Agent", ua)
            setTitle(name)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        }
        (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        Toast.makeText(this, "Mengunduh $name…", Toast.LENGTH_SHORT).show()
    }

    // File yang dibuat langsung oleh website (blob:), mis. hasil export Excel
    private fun downloadBlob(url: String, mime: String?) {
        val js = """
            (async function() {
              const r = await fetch('$url');
              const b = await r.blob();
              const fr = new FileReader();
              fr.onloadend = function() {
                AndroidBlob.save(fr.result, window.__dlName || '', b.type || '${mime ?: ""}');
                window.__dlName = '';
              };
              fr.readAsDataURL(b);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    inner class BlobSaver {
        @JavascriptInterface
        fun save(dataUrl: String, name: String, mime: String) {
            try {
                val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
                var fileName = name.ifBlank { "report_" + System.currentTimeMillis() }
                if (!fileName.contains('.')) {
                    fileName += when {
                        mime.contains("spreadsheet") || mime.contains("excel") -> ".xlsx"
                        mime.contains("csv") -> ".csv"
                        mime.contains("pdf") -> ".pdf"
                        else -> ""
                    }
                }
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime.ifBlank { "application/octet-stream" })
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Tidak bisa membuat file")
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Tersimpan di Download: $fileName", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Gagal menyimpan file: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appVisible = true
        webView.onResume()
        // Kembali ke aplikasi setelah lama ditinggal → langsung ambil data terbaru
        if (dashView.visibility == View.VISIBLE && lastOkAt != 0L && isStale()) {
            dashView.evaluateJavascript("refreshData()", null)
        }
    }

    override fun onPause() {
        appVisible = false
        CookieManager.getInstance().flush()
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
