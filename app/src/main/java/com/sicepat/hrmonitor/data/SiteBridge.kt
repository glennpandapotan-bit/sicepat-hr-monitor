package com.sicepat.hrmonitor.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class NeedLoginException : Exception("Sesi login habis. Silakan login ulang.")

/**
 * Mesin pengambil data.
 *
 * Aplikasi tidak pernah menyimpan password atau token. Login dilakukan di halaman SSO resmi
 * (layar Login), lalu WebView tersembunyi ini membuka halaman hr-external.sicepat.com seperti
 * browser biasa. Script kecil yang dipasang sebelum halaman berjalan:
 *   - meminta semua data dalam satu halaman (limit besar) pada permintaan yang dibuat website,
 *   - meneruskan JSON hasil API & hasil query Metabase (laporan kehadiran) ke aplikasi.
 * Aplikasi lalu menampilkan data itu dengan layar native.
 */
@SuppressLint("SetJavaScriptEnabled")
class SiteBridge(context: Context) {

    companion object {
        const val BASE = "https://hr-external.sicepat.com"
        private const val SSO_HOST = "sso.sicepat.com"
        private val ORIGINS = setOf("https://hr-external.sicepat.com", "https://metabase-data.sicepat.com")

        private const val HOOK_JS = """
(function(){
  if (window.__hrBridge) return; window.__hrBridge = 1;
  var isMeta = location.host.indexOf('metabase') >= 0;
  function send(kind, url, status, text) {
    try { HrBridge.postMessage(JSON.stringify({kind: kind, url: String(url), status: status, body: text})); } catch (e) {}
  }
  function interesting(u) {
    u = String(u || '');
    return isMeta ? (u.indexOf('/api/embed/') >= 0 && u.indexOf('/card/') >= 0)
                  : (u.indexOf('api.sicepat.io/v1/hr-external/') >= 0);
  }
  function rewrite(u) {
    if (isMeta) return u;
    try {
      var url = new URL(String(u), location.href);
      if (url.hostname === 'api.sicepat.io' && url.pathname.indexOf('/v1/hr-external/') === 0 && url.searchParams.has('limit')) {
        url.searchParams.set('limit', '5000'); url.searchParams.set('offset', '0');
        if (url.searchParams.has('page')) url.searchParams.set('page', '1');
        return url.toString();
      }
    } catch (e) {}
    return u;
  }
  var open = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (m, u) {
    var args = Array.prototype.slice.call(arguments);
    args[1] = rewrite(u);
    var x = this, target = args[1];
    if (interesting(target)) x.addEventListener('load', function () { send(isMeta ? 'meta' : 'api', target, x.status, x.responseText); });
    return open.apply(this, args);
  };
  if (window.fetch) {
    var f = window.fetch;
    window.fetch = function (input, init) {
      var u = (typeof input === 'string') ? input : (input && input.url);
      var nu = rewrite(u);
      if (typeof input === 'string') input = nu;
      return f.call(this, input, init).then(function (r) {
        if (interesting(nu)) r.clone().text().then(function (t) { send(isMeta ? 'meta' : 'api', nu, r.status, t); });
        return r;
      });
    };
  }
})();
"""

        /** Isi rentang tanggal di Laporan Kehadiran lalu klik Tampilkan. */
        private fun attendanceJs(date: String) = """
(async function(d){
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  for (let i = 0; i < 40 && document.querySelectorAll('.ant-picker-range input').length < 2; i++) await sleep(250);
  const inputs = document.querySelectorAll('.ant-picker-range input');
  if (inputs.length < 2) return;
  const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
  async function typeInto(el, val) {
    el.focus(); el.dispatchEvent(new MouseEvent('mousedown', {bubbles: true})); el.click(); await sleep(200);
    setter.call(el, val); el.dispatchEvent(new Event('input', {bubbles: true})); await sleep(200);
    el.dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true}));
    await sleep(300);
  }
  await typeInto(inputs[0], d); await typeInto(inputs[1], d);
  document.body.click(); await sleep(300);
  const btn = [...document.querySelectorAll('button')].find(b => /Tampilkan/i.test(b.innerText));
  if (btn) btn.click();
})('$date');
"""
    }

    data class Msg(val kind: String, val url: String, val status: Int, val body: String)

    val webView: WebView = WebView(context.applicationContext)
    private val messages = MutableSharedFlow<Msg>(extraBufferCapacity = 64)
    private val mutex = Mutex()
    @Volatile private var loginSignal: CompletableDeferred<Unit>? = null
    private var currentPath: String? = null

    init {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = false
            blockNetworkImage = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, HOOK_JS, ORIGINS)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(webView, "HrBridge", ORIGINS) { _, message, _, _, _ ->
                val text = message.data ?: return@addWebMessageListener
                runCatching {
                    val j = JSONObject(text)
                    messages.tryEmit(Msg(j.optString("kind"), j.optString("url"), j.optInt("status"), j.optString("body")))
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = checkLogin(url)
            override fun onPageFinished(view: WebView, url: String) {
                checkLogin(url)
                CookieManager.getInstance().flush()
            }
        }
    }

    /** WebView di HP mendukung fitur yang dibutuhkan (Android System WebView versi baru). */
    val supported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    private fun checkLogin(url: String) {
        val uri = Uri.parse(url)
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty()
        if (host.contains(SSO_HOST) || (host.contains("hr-external") && path.startsWith("/login"))) {
            currentPath = null
            loginSignal?.complete(Unit)
        }
    }

    /** Jalankan [block]; batalkan dan lempar [NeedLoginException] bila website pindah ke halaman login. */
    private suspend fun <T> awaitOrLogin(timeoutMs: Long, block: suspend CoroutineScope.() -> T): T {
        val login = CompletableDeferred<Unit>()
        loginSignal = login
        try {
            return withTimeout(timeoutMs) {
                coroutineScope {
                    val work = async { block() }
                    val waitLogin = async { login.await() }
                    select<T> {
                        work.onAwait { waitLogin.cancel(); it }
                        waitLogin.onAwait { work.cancel(); throw NeedLoginException() }
                    }
                }
            }
        } finally {
            loginSignal = null
        }
    }

    /** Buka halaman website dan tunggu respons API yang path-nya diakhiri [apiPath]. */
    suspend fun fetchApi(pagePath: String, apiPath: String, timeoutMs: Long = 60_000): JSONObject =
        mutex.withLock {
            val m = awaitOrLogin(timeoutMs) {
                val got = async(start = CoroutineStart.UNDISPATCHED) {
                    messages.first { it.kind == "api" && Uri.parse(it.url).path.orEmpty().endsWith(apiPath) }
                }
                currentPath = pagePath
                webView.loadUrl(BASE + pagePath)
                got.await()
            }
            if (m.status == 401 || m.status == 403) throw NeedLoginException()
            if (m.status !in 200..299) throw IllegalStateException("Server SiCepat membalas kode ${m.status}")
            JSONObject(m.body)
        }

    /**
     * Ambil laporan kehadiran per tanggal (satu query per hari, karena Metabase membatasi
     * 2.000 baris per query). [onDay] dipanggil setiap satu tanggal selesai.
     */
    suspend fun fetchAttendance(
        dates: List<LocalDate>,
        onDay: suspend (LocalDate, List<String>, List<List<String>>) -> Unit,
    ) = mutex.withLock {
        if (dates.isEmpty()) return@withLock
        if (currentPath != "/report-attendance") {
            awaitOrLogin(30_000) {
                currentPath = "/report-attendance"
                webView.loadUrl("$BASE/report-attendance")
                delay(3000)
            }
        }
        val fmtIn = DateTimeFormatter.ISO_LOCAL_DATE
        val fmtRow = DateTimeFormatter.ofPattern("dd-MM-yyyy")
        for (d in dates) {
            val wanted = d.format(fmtRow)
            val m = awaitOrLogin(60_000) {
                val got = async(start = CoroutineStart.UNDISPATCHED) {
                    messages.first { msg -> isAttendanceFor(msg, wanted) }
                }
                webView.evaluateJavascript(attendanceJs(d.format(fmtIn)), null)
                got.await()
            }
            val data = JSONObject(m.body).getJSONObject("data")
            val colsJ = data.getJSONArray("cols")
            val cols = (0 until colsJ.length()).map {
                val c = colsJ.getJSONObject(it)
                c.optString("display_name").ifBlank { c.optString("name") }
            }
            val rowsJ = data.getJSONArray("rows")
            val rows = (0 until rowsJ.length()).map { r ->
                val a = rowsJ.getJSONArray(r)
                (0 until a.length()).map { i -> if (a.isNull(i)) "" else a.get(i).toString() }
            }
            onDay(d, cols, rows)
        }
    }

    private fun isAttendanceFor(m: Msg, wanted: String): Boolean {
        if (m.kind != "meta" || m.status !in 200..299) return false
        val data = runCatching { JSONObject(m.body).optJSONObject("data") }.getOrNull() ?: return false
        val cols = data.optJSONArray("cols") ?: return false
        val names = (0 until cols.length()).map { cols.optJSONObject(it)?.optString("display_name").orEmpty() }
        if (names.none { it.equals("KETERANGAN", true) }) return false
        val rows = data.optJSONArray("rows") ?: return false
        return rows.length() == 0 || rows.optJSONArray(0)?.optString(0) == wanted
    }
}
