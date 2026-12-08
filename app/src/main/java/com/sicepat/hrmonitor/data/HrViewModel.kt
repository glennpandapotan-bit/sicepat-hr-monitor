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

    val dashState = MutableStateFlow(Section())
    val fptkState = MutableStateFlow(Section())
    val empState = MutableStateFlow(Section())
    val attState = MutableStateFlow(Section())

    /** true → tampilkan layar login SSO resmi. */
    val needLogin = MutableStateFlow(false)

    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            loadCache()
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
