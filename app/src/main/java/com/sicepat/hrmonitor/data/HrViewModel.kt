package com.sicepat.hrmonitor.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

data class Section(
    val loading: Boolean = false,
    val error: String? = null,
    val updatedAt: Long = 0L,
    val progress: String? = null,
)

/** Format ringkasan: FPTK / ID karyawan / nama / gerai / jabatan. */
fun formatEmployees(f: Fptk, employees: List<JSONObject>): String =
    employees.joinToString("\n\n") { e ->
        listOf(
            f.fptkId,
            e.str("nik").ifBlank { "(NIK belum terbit)" },
            e.str("name").trim(),
            e.str("branch.branch_name").ifBlank { f.branch },
            e.str("position.name"),
        ).joinToString("\n")
    }

/** Template pesan cara login GreatDay & TMS POD. */
fun loginTemplate(nama: String, gerai: String, nik: String): String = """
$nama
$gerai
* Cara login GREATDAY :
1. Username : $nik
2. PERUSAHAAN : PT Sicepat Ekspres Indonesia (ketik sicepat lalu ketika muncul di klik)
3. PASSWORD : sicepat123 (Huruf kecil semua)

* Cara login TMS POD :
1.Masukan NIK KARYAWAN : $nik
2.Masukan Password: *Password cek by email masing masing*

Download 2 Aplikasi Di playstore:
1. Sicepat POD
2. Greatday 8

*WAJIB ABSEN MASUK DAN PULANG BY GREATDAY 8, AGAR TIDAK SELISIH PEMBAYARAN*
*ABSEN WAJIB DI HUB*
""".trim()

/** Pesan untuk karyawan baru setelah KIRIM. */
data class WelcomeMsg(val name: String, val phone: String, val text: String)

fun formatWelcome(f: Fptk, employees: List<JSONObject>): List<WelcomeMsg> =
    employees.map { e ->
        val nik = e.str("nik").ifBlank { "(NIK belum terbit)" }
        val nama = e.str("name").trim()
        val gerai = e.str("branch.branch_name").ifBlank { f.branch }
        loginTemplate(nama, gerai, nik).let { WelcomeMsg(nama, e.str("phone_number"), it) }
    }

class HrViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        /** Kehadiran diambil mulai tanggal ini. */
        val ATTENDANCE_START: LocalDate = LocalDate.of(2026, 12, 1)
    }

    val bridge = SiteBridge(app)
    private val dir = File(app.filesDir, "cache").apply { mkdirs() }

    private val _dashboard = MutableStateFlow<Dashboard?>(null)
    val dashboard: StateFlow<Dashboard?> = _dashboard.asStateFlow()
    private val _fptk = MutableStateFlow<List<Fptk>>(emptyList())
    val fptk: StateFlow<List<Fptk>> = _fptk.asStateFlow()
    private val _employees = MutableStateFlow<List<Employee>>(emptyList())
    val employees: StateFlow<List<Employee>> = _employees.asStateFlow()
    private val _attendance = MutableStateFlow<Map<LocalDate, List<AttendanceRow>>>(emptyMap())
    val attendance: StateFlow<Map<LocalDate, List<AttendanceRow>>> = _attendance.asStateFlow()

    /** Database kandidat dari Form Respon. */
    val kandidatSettings = KandidatSettings(app)
    private val _kandidat = MutableStateFlow<List<KandidatRow>>(emptyList())
    val kandidat: StateFlow<List<KandidatRow>> = _kandidat.asStateFlow()
    val kandidatState = MutableStateFlow(Section())

    val dashState = MutableStateFlow(Section())
    val fptkState = MutableStateFlow(Section())
    val empState = MutableStateFlow(Section())
    val attState = MutableStateFlow(Section())

    /** Ringkasan karyawan baru setelah KIRIM (format untuk dibagikan). */
    val submitted = MutableStateFlow<String?>(null)
    /** Pesan login GreatDay & TMS POD untuk karyawan baru, tampil setelah dialog ringkasan ditutup. */
    val welcome = MutableStateFlow<List<WelcomeMsg>>(emptyList())
    val watching = MutableStateFlow<String?>(null)
    private var watchJob: Job? = null

    /** true → tampilkan layar login SSO resmi. */
    val needLogin = MutableStateFlow(false)

    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            loadCache()
            if (kandidatSettings.ready) refreshKandidat()
            refreshAll()
        }
    }

    // ------------------------------------------------------------------ cache

    private fun file(name: String) = File(dir, name)

    private suspend fun loadCache() = withContext(Dispatchers.IO) {
        runCatching {
            file("dashboard.json").takeIf { it.exists() }?.let {
                _dashboard.value = Dashboard.from(JSONObject(it.readText()))
                dashState.value = Section(updatedAt = it.lastModified())
            }
        }
        runCatching {
            file("fptk.json").takeIf { it.exists() }?.let {
                _fptk.value = parseFptk(JSONObject(it.readText()))
                fptkState.value = Section(updatedAt = it.lastModified())
            }
        }
        runCatching {
            file("employees.json").takeIf { it.exists() }?.let {
                _employees.value = parseEmployees(JSONObject(it.readText()))
                empState.value = Section(updatedAt = it.lastModified())
            }
        }
        val att = mutableMapOf<LocalDate, List<AttendanceRow>>()
        var last = 0L
        dir.listFiles { f -> f.name.startsWith("att_") }?.forEach { f ->
            runCatching {
                val d = LocalDate.parse(f.name.removePrefix("att_").removeSuffix(".json"))
                val j = JSONObject(f.readText())
                att[d] = toRows(d, j.getJSONArray("cols"), j.getJSONArray("rows"))
                last = maxOf(last, f.lastModified())
            }
        }
        _attendance.value = att
        if (att.isNotEmpty()) attState.value = Section(updatedAt = last)
        runCatching {
            file("kandidat.json").takeIf { it.exists() }?.let {
                _kandidat.value = parseKandidat(JSONObject(it.readText()))
                kandidatState.value = Section(updatedAt = it.lastModified())
            }
        }
    }

    private fun parseKandidat(j: JSONObject): List<KandidatRow> {
        val colsJ = j.getJSONArray("cols")
        val cols = (0 until colsJ.length()).map { colsJ.getString(it) }
        val rows = j.getJSONArray("rows")
        return (0 until rows.length()).map { i ->
            val r = rows.getJSONArray(i)
            KandidatRow(cols, (0 until r.length()).map { r.optString(it) })
        }.sortedByDescending { it.time }
    }

    /** Muat ulang database kandidat (tidak memakai login SiCepat). */
    fun refreshKandidat() {
        if (kandidatState.value.loading) return
        if (!kandidatSettings.ready) {
            kandidatState.value = kandidatState.value.copy(error = "Isi URL Apps Script & token di ⚙️ Pengaturan dulu.")
            return
        }
        viewModelScope.launch {
            kandidatState.value = kandidatState.value.copy(loading = true, error = null, progress = "data kandidat")
            try {
                val j = KandidatApi.list(kandidatSettings)
                _kandidat.value = withContext(Dispatchers.Default) { parseKandidat(j) }
                withContext(Dispatchers.IO) { file("kandidat.json").writeText(j.toString()) }
                kandidatState.value = Section(updatedAt = System.currentTimeMillis())
            } catch (e: Exception) {
                kandidatState.value = kandidatState.value.copy(loading = false, progress = null, error = "Gagal memuat kandidat: ${e.message}")
            }
        }
    }

    private fun parseFptk(root: JSONObject): List<Fptk> =
        largestObjectArray(root.optJSONObject("data") ?: root).map { Fptk(it) }
            .sortedByDescending { it.createdAt }

    private fun parseEmployees(root: JSONObject): List<Employee> =
        largestObjectArray(root.optJSONObject("data") ?: root).map { Employee(it) }
            .sortedBy { it.name.lowercase() }

    private fun toRows(d: LocalDate, cols: JSONArray, rows: JSONArray): List<AttendanceRow> {
        val c = (0 until cols.length()).map { cols.getString(it) }
        return (0 until rows.length()).map { i ->
            val r = rows.getJSONArray(i)
            AttendanceRow(d, c, (0 until r.length()).map { r.getString(it) })
        }
    }

    // ------------------------------------------------------------------ refresh

    fun refreshAll() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            if (!bridge.supported) {
                val msg = "Android System WebView di HP ini terlalu lama. Perbarui \"Android System WebView\" di Play Store."
                listOf(dashState, fptkState, empState, attState).forEach { it.value = it.value.copy(error = msg) }
                return@launch
            }
            if (!refreshDashboard()) return@launch
            if (!refreshFptk()) return@launch
            if (!refreshEmployees()) return@launch
            refreshAttendance()
        }
    }

    /** Muat ulang satu bagian saja. */
    fun refresh(section: String) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            when (section) {
                "dashboard" -> { refreshDashboard(); refreshFptk() }
                "fptk" -> refreshFptk()
                "employees" -> refreshEmployees()
                "attendance" -> refreshAttendance()
            }
        }
    }

    /** ID karyawan yang sudah ada di FPTK (patokan untuk mendeteksi karyawan baru). */
    fun employeeIds(fptkId: String): Set<String> =
        _fptk.value.firstOrNull { it.fptkId == fptkId }?.employees?.map { it.str("id") }?.toSet().orEmpty()

    /**
     * Setelah KIRIM: muat ulang FPTK beberapa kali sampai karyawan baru muncul (dan NIK-nya terbit),
     * lalu siapkan teks ringkasan.
     */
    fun watchNewEmployees(fptkId: String, baseline: Set<String>) {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            watching.value = fptkId
            var last: Pair<Fptk, List<JSONObject>>? = null
            for (i in 0 until 10) {
                kotlinx.coroutines.delay(if (i == 0) 6_000 else 12_000)
                if (refreshJob?.isActive == true) continue
                runCatching { refreshFptkNow() }
                val f = _fptk.value.firstOrNull { it.fptkId == fptkId } ?: continue
                val fresh = f.employees.filter { it.str("id") !in baseline }
                if (fresh.isEmpty()) continue
                last = f to fresh
                if (fresh.all { it.str("nik").isNotBlank() }) break
            }
            watching.value = null
            last?.let { (f, list) -> welcome.value = formatWelcome(f, list); submitted.value = formatEmployees(f, list) }
        }
    }

    private suspend fun refreshFptkNow() {
        val j = bridge.fetchApi("/fptk/list", "/employee-fulfillment/fptk", 90_000)
        _fptk.value = withContext(Dispatchers.Default) { parseFptk(j) }
        withContext(Dispatchers.IO) { file("fptk.json").writeText(j.toString()) }
        fptkState.value = fptkState.value.copy(updatedAt = System.currentTimeMillis(), error = null)
    }

    fun onLoggedIn() {
        needLogin.value = false
        refreshAll()
    }

    private suspend fun guard(state: MutableStateFlow<Section>, block: suspend () -> Unit): Boolean {
        state.value = state.value.copy(loading = true, error = null)
        return try {
            block()
            state.value = state.value.copy(loading = false, error = null, progress = null, updatedAt = System.currentTimeMillis())
            true
        } catch (e: NeedLoginException) {
            state.value = state.value.copy(loading = false, progress = null, error = e.message)
            needLogin.value = true
            false
        } catch (e: TimeoutCancellationException) {
            state.value = state.value.copy(loading = false, progress = null,
                error = "Website SiCepat tidak merespons. Periksa koneksi lalu coba lagi.")
            true // lanjutkan bagian lain
        } catch (e: Exception) {
            state.value = state.value.copy(loading = false, progress = null, error = e.message ?: e.toString())
            true
        }
    }

    private suspend fun refreshDashboard() = guard(dashState) {
        val j = bridge.fetchApi("/dashboard", "/v1/hr-external/dashboard")
        _dashboard.value = Dashboard.from(j)
        withContext(Dispatchers.IO) { file("dashboard.json").writeText(j.toString()) }
    }

    private suspend fun refreshFptk() = guard(fptkState) {
        val j = bridge.fetchApi("/fptk/list", "/employee-fulfillment/fptk", 90_000)
        _fptk.value = withContext(Dispatchers.Default) { parseFptk(j) }
        withContext(Dispatchers.IO) { file("fptk.json").writeText(j.toString()) }
    }

    private suspend fun refreshEmployees() = guard(empState) {
        val j = bridge.fetchApi("/input-employee/list", "/employee-fulfillment/employees", 120_000)
        _employees.value = withContext(Dispatchers.Default) { parseEmployees(j) }
        withContext(Dispatchers.IO) { file("employees.json").writeText(j.toString()) }
    }

    /** Tanggal yang belum ada di cache, ditambah hari ini & kemarin (data bisa masih berubah). */
    private fun datesToFetch(): List<LocalDate> {
        val today = todayWib()
        val have = _attendance.value.keys
        val out = mutableListOf<LocalDate>()
        var d = ATTENDANCE_START
        while (!d.isAfter(today)) {
            if (d !in have || !d.isBefore(today.minusDays(1))) out += d
            d = d.plusDays(1)
        }
        return out
    }

    private suspend fun refreshAttendance() = guard(attState) {
        val dates = datesToFetch()
        var done = 0
        attState.value = attState.value.copy(progress = "0/${dates.size} hari")
        bridge.fetchAttendance(dates) { d, cols, rows ->
            val list = rows.map { AttendanceRow(d, cols, it) }
            _attendance.value = _attendance.value + (d to list)
            done++
            attState.value = attState.value.copy(progress = "$done/${dates.size} hari")
            withContext(Dispatchers.IO) {
                val j = JSONObject()
                    .put("cols", JSONArray(cols))
                    .put("rows", JSONArray(rows.map { JSONArray(it) }))
                file("att_$d.json").writeText(j.toString())
            }
        }
    }
}
