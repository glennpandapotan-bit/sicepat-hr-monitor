package com.sicepat.hrmonitor.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Data PIC & pilihan bawaan untuk Form Penonaktifan — disimpan hanya di HP ini. */
class NonaktifSettings(context: Context) {
    private val p = context.getSharedPreferences("nonaktif", Context.MODE_PRIVATE)
    var picNik: String
        get() = p.getString("picNik", "").orEmpty()
        set(v) = p.edit().putString("picNik", v.trim()).apply()
    var picHp: String
        get() = p.getString("picHp", "").orEmpty()
        set(v) = p.edit().putString("picHp", normalizeHp(v)).apply()
    var alasan: String
        get() = p.getString("alasan", "Replacement").orEmpty()
        set(v) = p.edit().putString("alasan", v.trim()).apply()
    var keterangan: String
        get() = p.getString("ket", DEFAULT_KET).orEmpty()
        set(v) = p.edit().putString("ket", v.trim().ifBlank { DEFAULT_KET }).apply()

    /** Wilayah yang pernah dipakai per cabang (mengalahkan tebakan dari provinsi). */
    fun wilayahLearned(branch: String): String =
        if (branch.isBlank()) "" else p.getString("wil:" + branch.uppercase(), "").orEmpty()
    fun learnWilayah(branch: String, wilayah: String) {
        if (branch.isNotBlank() && wilayah.isNotBlank()) p.edit().putString("wil:" + branch.uppercase(), wilayah).apply()
    }

    /** Pengajuan yang dikirim dari aplikasi ini (terbaru di depan). */
    fun submitted(): List<Pengajuan> {
        val arr = runCatching { JSONArray(p.getString("submitted", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
            Pengajuan(it.optString("nik"), it.optString("nama"), it.optString("kategori"), it.optLong("time"))
        }
    }

    fun addSubmitted(nik: String, nama: String, kategori: String) {
        if (nik.isBlank()) return
        val list = listOf(Pengajuan(nik.trim(), nama.trim(), kategori.trim(), System.currentTimeMillis())) +
            submitted().filter { !it.nik.equals(nik.trim(), true) }
        val arr = JSONArray()
        list.take(300).forEach {
            arr.put(JSONObject().put("nik", it.nik).put("nama", it.nama).put("kategori", it.kategori).put("time", it.time))
        }
        p.edit().putString("submitted", arr.toString()).apply()
    }

    fun removeSubmitted(nik: String) {
        val arr = JSONArray()
        submitted().filter { it.nik != nik }.forEach {
            arr.put(JSONObject().put("nik", it.nik).put("nama", it.nama).put("kategori", it.kategori).put("time", it.time))
        }
        p.edit().putString("submitted", arr.toString()).apply()
    }
}

const val DEFAULT_KET = "Kandidat replacement sudah di gerai, mohon nonaktif hari ini"

class Pengajuan(val nik: String, val nama: String, val kategori: String, val time: Long)

/** Nomor HP untuk form: hanya angka, diawali 8 (tanpa 0 / 62 / +62). */
fun normalizeHp(raw: String): String {
    var d = raw.filter { it.isDigit() }
    if (d.startsWith("62")) d = d.drop(2)
    while (d.startsWith("0")) d = d.drop(1)
    return d
}

/** Satu baris tab Resign. Status: Done = NIK sudah nonaktif, Reject = ditolak, kosong = belum diproses. */
class ResignRow(cols: List<String>, values: List<String>) {
    private val m = cols.zip(values + List(maxOf(0, cols.size - values.size)) { "" }).toMap()
    private fun v(k: String) = m[k].orEmpty().trim()
    val waktu = v("Waktu")
    val wilayah = v("Wilayah")
    val nik = v("NIK")
    val nama = v("Nama")
    val jenis = v("Jenis")
    val tanggalResign = v("Tanggal Resign")
    val alasan = v("Alasan")
    val jabatan = v("Jabatan")
    val kategori = v("Kategori")
    val status = v("Status")
    val done get() = status.equals("Done", true)
    val rejected get() = status.equals("Reject", true)
    val statusLabel get() = when {
        done -> "Sudah nonaktif"
        rejected -> "Ditolak"
        status.isNotBlank() -> status
        else -> "Menunggu proses"
    }
    val searchText = listOf(nik, nama, wilayah, jenis, jabatan, kategori, alasan).joinToString(" ").lowercase()
}

object ResignApi {
    private fun rows(j: JSONObject): List<ResignRow> {
        val cols = j.optJSONArray("cols")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: return emptyList()
        val rows = j.optJSONArray("rows") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONArray(it) }.map { r ->
            ResignRow(cols, (0 until r.length()).map { r.optString(it) })
        }
    }

    /** Pengajuan terbaru (± 4 bulan), terbaru di depan. */
    suspend fun recent(s: KandidatSettings): List<ResignRow> =
        rows(KandidatApi.get(s, mapOf("action" to "resign"), readTimeoutMs = 120_000)).asReversed()

    /** Pengajuan terakhir untuk NIK tertentu (dicari di seluruh sheet). */
    suspend fun byNik(s: KandidatSettings, niks: List<String>): List<ResignRow> {
        if (niks.isEmpty()) return emptyList()
        return niks.chunked(40).flatMap { part ->
            rows(KandidatApi.get(s, mapOf("action" to "resign", "nik" to part.joinToString(",")), readTimeoutMs = 120_000))
        }
    }
}
