package com.sicepat.hrmonitor.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ------------------------------------------------------------------ JSON helpers

/** Ambil nilai dengan path bertitik, mis. "branch.branch_name". */
fun JSONObject.path(p: String): Any? {
    var cur: Any? = this
    for (k in p.split('.')) {
        cur = (cur as? JSONObject)?.opt(k) ?: return null
        if (cur == JSONObject.NULL) return null
    }
    return cur
}

fun JSONObject.str(p: String): String = when (val v = path(p)) {
    null -> ""
    is JSONObject, is JSONArray -> ""
    else -> v.toString().trim()
}

fun JSONObject.int(p: String): Int = when (val v = path(p)) {
    is Number -> v.toInt()
    is String -> v.trim().toIntOrNull() ?: 0
    else -> 0
}

fun JSONObject.bool(p: String): Boolean = when (val v = path(p)) {
    is Boolean -> v
    is String -> v.equals("true", true)
    is Number -> v.toInt() != 0
    else -> false
}

fun JSONObject.arr(p: String): JSONArray = path(p) as? JSONArray ?: JSONArray()

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** Cari daftar objek terbesar di dalam respons API (strukturnya: data.<nama>[]). */
fun largestObjectArray(root: Any?): List<JSONObject> {
    var best: List<JSONObject> = emptyList()
    fun walk(o: Any?) {
        when (o) {
            is JSONArray -> {
                val objs = o.objects()
                if (objs.size == o.length() && objs.size > best.size) best = objs
                for (i in 0 until o.length()) walk(o.opt(i))
            }
            is JSONObject -> o.keys().forEach { walk(o.opt(it)) }
        }
    }
    walk(root)
    return best
}

/** Semua pasangan kunci-nilai (rata) untuk halaman detail. */
fun JSONObject.flatten(prefix: String = ""): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    keys().forEach { k ->
        val name = if (prefix.isEmpty()) k else "$prefix.$k"
        when (val v = opt(k)) {
            is JSONObject -> out += v.flatten(name)
            is JSONArray -> if (v.length() > 0 && v.optJSONObject(0) == null) {
                out += name to (0 until v.length()).joinToString(", ") { v.opt(it).toString() }
            }
            null, JSONObject.NULL -> {}
            else -> {
                val s = v.toString().trim()
                if (s.isNotEmpty() && !s.startsWith("0001-01-01")) out += name to s
            }
        }
    }
    return out
}

// ------------------------------------------------------------------ format helpers

private val WIB: ZoneId = ZoneId.of("Asia/Jakarta")
private val ID = Locale("id", "ID")
val DATE_ID: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", ID)
val DATE_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", ID)
val DATE_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", ID)

/** "2026-12-07T17:00:00Z" → "8 Des 2026" (waktu WIB). */
fun isoToDate(s: String): String = try {
    if (s.isBlank() || s.startsWith("0001")) "-"
    else OffsetDateTime.parse(s).atZoneSameInstant(WIB).format(DATE_ID)
} catch (e: Exception) { s }

fun todayWib(): LocalDate = LocalDate.now(WIB)

fun prettyKey(k: String): String = k.replace('.', ' ').replace('_', ' ')
    .split(' ').filter { it.isNotBlank() }
    .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

fun Int.fmt(): String = String.format(ID, "%,d", this)

// ------------------------------------------------------------------ models

data class Dashboard(
    val employeeTotal: Int,
    val active: Int,
    val inactive: Int,
    val registeredSunfish: Int,
    val unregisteredSunfish: Int,
    val requestManpower: Int,
    val notYetInputed: Int,
    val replacement: Int,
    val replaceFor: Int,
    val replaceBy: Int,
) {
    companion object {
        fun from(root: JSONObject): Dashboard {
            val d = root.optJSONObject("data") ?: root
            return Dashboard(
                employeeTotal = d.int("employee.total"),
                active = d.int("employee.active"),
                inactive = d.int("employee.inactive"),
                registeredSunfish = d.int("employee.registered_sunfish"),
                unregisteredSunfish = d.int("employee.unregistered_sunfish"),
                requestManpower = d.int("employee.total_request_manpower"),
                notYetInputed = d.int("employee.not_yet_inputed"),
                replacement = d.int("employee.total_replacement"),
                replaceFor = d.int("employee.replace_for"),
                replaceBy = d.int("employee.replace_by"),
            )
        }
    }
}

class Fptk(val raw: JSONObject) {
    val fptkId = raw.str("fptk_id")
    val branch = raw.str("branch.branch_name")
    val branchCode = raw.str("branch.branch_code")
    val city = raw.str("branch.city.city_name")
    val province = raw.str("branch.province.province_name")
    val status = raw.str("request_status")
    val inputStatus = raw.str("input_status")
    val validationStatus = raw.str("validation_status")
    val category = raw.str("fptk_category.name").ifBlank { raw.str("category.name") }
    val requestedBy = raw.str("requested_by.name")
    val start = raw.str("required_date.start")
    val end = raw.str("required_date.end")
    val required = raw.int("required_man_power")
    val inputted = raw.int("total_inputted_empl")
    val submitted = raw.int("total_submitted_empl")
    val createdAt = raw.str("created_at")
    val notesOps = raw.str("notes_ops")
    val notesHrd = raw.str("notes_hrd")
    val employees: List<JSONObject> = raw.arr("employees").objects()
    val positions: List<JSONObject> = raw.arr("positions").objects()
    /** End date sudah lewat (FPTK kedaluwarsa). */
    val expired: Boolean = try {
        end.isNotBlank() && !end.startsWith("0001") && OffsetDateTime.parse(end).toInstant().isBefore(java.time.Instant.now())
    } catch (e: Exception) { false }
    /** Kuota sebenarnya = jumlah man_power semua posisi (cadangan: required_man_power). */
    val quota: Int = positions.sumOf { it.int("man_power") }.takeIf { it > 0 } ?: required
    val missing: Int get() = (quota - inputted).coerceAtLeast(0)
    /**
     * Perlu input: status "Submit to OS" (hanya status ini yang tombol Tambah-nya aktif di website),
     * kuota belum terpenuhi, dan end date belum lewat.
     */
    val needsInput: Boolean get() = status.equals("Submit to OS", true) && inputted < quota && !expired
    val searchText = listOf(fptkId, branch, city, province, category, requestedBy, status).joinToString(" ").lowercase()
}

class Employee(val raw: JSONObject) {
    val name = raw.str("name")
    val nik = raw.str("nik")
    val ktp = raw.str("ktp_number")
    val phone = raw.str("phone_number")
    val email = raw.str("email")
    val gender = raw.str("gender")
    val birthPlace = raw.str("pob")
    val birthDate = raw.str("bod")
    val address = raw.str("address.street")
    val religion = raw.str("religion")
    val bank = raw.str("bank_provider")
    val bankAccount = raw.str("bank_account")
    val fptkId = raw.str("fptk_id")
    val branch = raw.str("branch.branch_name")
    val city = raw.str("branch.city.city_name")
    val province = raw.str("branch.province.province_name")
    val position = raw.str("position.name")
    val positionCode = raw.str("position.code")
    val shift = raw.str("shift.shift")
    val entryDate = raw.str("entry_date")
    val active = raw.bool("is_active")
    val sunfish = raw.bool("is_registered_sunfish")
    val verified = raw.bool("is_verified")
    val replacement = raw.bool("is_replacement")
    val resignDate = raw.str("resign_date")
    val statusEmployee = raw.str("status_employee")
    val relationship = raw.str("employee_category_relationship")
    val searchText = listOf(name, nik, ktp, phone, branch, city, position, fptkId).joinToString(" ").lowercase()
}

/** Satu baris laporan kehadiran (dari Metabase). */
class AttendanceRow(val date: LocalDate, val cols: List<String>, val values: List<String>) {
    private fun col(vararg names: String): String {
        for (n in names) {
            val i = cols.indexOfFirst { it.equals(n, true) }
            if (i >= 0) return values.getOrNull(i).orEmpty()
        }
        return ""
    }
    val employeeNo get() = col("Employee No", "employee_no")
    val name get() = col("Employee Name", "employee_name")
    val position get() = col("Position")
    val branch get() = col("BRANCH", "Branch")
    val costCenter get() = col("Cost Center")
    val region get() = col("Region")
    val vendor get() = col("Vendor")
    val employeeStatus get() = col("Status Karyawan")
    val status: String get() = col("KETERANGAN", "Keterangan").ifBlank { "-" }
    val searchText by lazy { listOf(employeeNo, name, position, branch, region).joinToString(" ").lowercase() }
}

/** Urutan & warna status kehadiran. */
val ATTENDANCE_STATUSES = listOf("Hadir", "Absen Tidak Lengkap", "Alfa", "Cuti", "Karyawan OFF", "-")
