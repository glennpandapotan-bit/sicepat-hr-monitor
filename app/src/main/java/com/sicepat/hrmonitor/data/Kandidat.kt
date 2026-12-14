package com.sicepat.hrmonitor.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Pengaturan pencarian kandidat (URL Apps Script & token) — disimpan hanya di HP ini. */
class KandidatSettings(context: Context) {
    private val p = context.getSharedPreferences("kandidat", Context.MODE_PRIVATE)
    var url: String
        get() = p.getString("url", "").orEmpty()
        set(v) = p.edit().putString("url", v.trim()).apply()
    var token: String
        get() = p.getString("token", "").orEmpty()
        set(v) = p.edit().putString("token", v.trim()).apply()
    val ready get() = url.startsWith("https://script.google.com/") && token.isNotBlank()
}

/** Satu baris dari sheet "FORM RESPON SICEPAT PERISAI" (Kandidat / Kandidat PTU). */
class Kandidat(val raw: JSONObject) {
    private fun g(vararg keys: String): String {
        for (k in keys) { val v = raw.optString(k).trim(); if (v.isNotEmpty()) return v }
        return ""
    }
    val sheet = g("_sheet")
    val timestamp = g("Timestamp")
    val ktp = g("NIK KTP").filter { it.isDigit() }
    val name = g("Nama lengkap")
    val email = g("Email")
    val pob = g("Tempat lahir")
    val dob = g("Tanggal lahir")
    val genderRaw = g("Jenis kelamin")
    val gender = when (genderRaw.uppercase()) {
        "L", "LAKI-LAKI", "LAKI LAKI", "PRIA" -> "Laki-laki"
        "P", "PEREMPUAN", "WANITA" -> "Perempuan"
        else -> genderRaw
    }
    val maritalRaw = g("Status pernikahan")
    val religion = g("Agama")
    val phone = g("Nomor whatsapp").filter { it.isDigit() || it == '+' }
    val bankRaw = g("Bank")
    val bankAccount = g("Nomor rek").filter { it.isDigit() }
    val bankOwner = g("Pemilik rek")
    val simTypeRaw = g("Tipe Sim")
    val simType = simTypeRaw.uppercase().removePrefix("SIM").trim()
    val simNo = g("No SIM")
    val simExp = g("Expired SIM")
    val position = g("Posisi")
    val area = g("Area Penempatan 1")
    val motherName = g("Nama Ibu Kandung")
    val kk = g("No KK")

    /** Punya SIM = ada data SIM (jenis/nomor) DAN ada foto SIM. Selain itu → "Tidak Punya". */
    val hasSim: Boolean = (simNo.isNotBlank() || simTypeRaw.isNotBlank()) && g("Foto SIM").isNotEmpty()

    /**
     * Dokumen yang diunggah otomatis: label kolom di form SiCepat → kolom foto di sheet.
     * Jika tidak punya SIM, lampiran "SURAT PERNYATAAN SIM" diisi foto KTP.
     */
    val documents: List<Pair<String, String>> = DOC_MAP.mapNotNull { (label, field) ->
        // Tidak punya SIM → lampiran berganti jadi "SURAT PERNYATAAN SIM", diisi foto KTP
        if (label == "SIM" && !hasSim) {
            if (g("Foto KTP").isNotEmpty()) "SURAT PERNYATAAN SIM" to "Foto KTP" else null
        } else if (g(field).isNotEmpty()) label to field else null
    }

    /** Alamat sesuai KTP (kolom kedua Kel/Kec/Kota), cadangan: alamat domisili. */
    val address: String = run {
        val ktpAddr = g("Alamat ktp")
        if (ktpAddr.isNotEmpty()) {
            listOf(ktpAddr, g("Kel 2").let { if (it.isNotEmpty()) "Kel. $it" else "" },
                g("Kec 2").let { if (it.isNotEmpty()) "Kec. $it" else "" }, g("Kota 2"), g("Kode pos"))
                .filter { it.isNotBlank() }.joinToString(", ")
        } else {
            listOf(g("Alamat domisili"), g("Kel").let { if (it.isNotEmpty()) "Kel. $it" else "" },
                g("Kec").let { if (it.isNotEmpty()) "Kec. $it" else "" }, g("Kota"), g("Kode pos domisili"))
                .filter { it.isNotBlank() }.joinToString(", ")
        }
    }

    /** Data untuk script pengisi form. */
    fun toFillJson(): JSONObject {
        val m = maritalRaw.uppercase().replace(" ", "")
        val (marital, maritalAlt) = when {
            m.startsWith("TK") || m.contains("BELUM") || m.contains("LAJANG") ->
                "Belum Kawin" to listOf("Belum Menikah", "Lajang", "Single", "TK")
            m.startsWith("K") || m.contains("KAWIN") || m.contains("MENIKAH") ->
                "Kawin" to listOf("Menikah", "Married", "K")
            m.contains("CERAI") || m.startsWith("HB") || m.startsWith("JANDA") || m.startsWith("DUDA") ->
                "Cerai" to listOf("Cerai Hidup", "Cerai Mati", "Janda", "Duda", "Divorce")
            else -> maritalRaw to emptyList()
        }
        val b = bankRaw.lowercase().trim()
        val (bank, bankAlt) = when {
            b.contains("artos") || b.contains("jago") -> "JAGO" to listOf("Bank Jago", "ARTOS")
            b.contains("bsi") || b.contains("syariah indonesia") -> "BSI" to listOf("Bank Syariah Indonesia")
            b.contains("sea") -> "SEABANK" to listOf("Sea Bank", "Bank Seabank")
            b.contains("mandiri") -> "MANDIRI" to listOf("Bank Mandiri")
            b.contains("bca") && b.contains("syariah") -> "BCASYARIAH" to listOf("BCA Syariah")
            b.contains("bca") -> "BCA" to listOf("Bank Central Asia")
            b.contains("bri") -> "BRI" to listOf("Bank Rakyat Indonesia")
            b.contains("bni") -> "BNI" to listOf("Bank Negara Indonesia")
            b.contains("btn") -> "BTN" to listOf("Bank Tabungan Negara")
            b.contains("cimb") -> "CIMB" to listOf("CIMB Niaga")
            b.contains("danamon") -> "DANAMON" to listOf("Bank Danamon")
            b.contains("permata") -> "PERMATA" to listOf("Bank Permata")
            else -> bankRaw.uppercase() to listOf(bankRaw)
        }
        // Jika bank tidak ada di daftar SiCepat (atau kosong) → pilih "Other", No Rekening = norek/nama/bank
        val bankAccountOther = listOf(
            bankAccount,
            bankOwner.trim().ifBlank { name }.uppercase(),
            bankRaw.trim().uppercase().ifBlank { "-" },
        ).joinToString("/")
        return JSONObject()
            .put("hasSim", hasSim).put("bankAccountOther", bankAccountOther).put("bankEmpty", bankRaw.isBlank())
            .put("ktp", ktp).put("name", name).put("email", email).put("pob", pob).put("dob", dob)
            .put("gender", gender).put("marital", marital).put("maritalAlt", org.json.JSONArray(maritalAlt))
            .put("religion", religion).put("address", cleanAddress(address)).put("phone", phone)
            .put("simType", simType).put("simNo", simNo).put("simExp", simExp)
            .put("bank", bank).put("bankAlt", org.json.JSONArray(bankAlt)).put("bankAccount", bankAccount)
    }
}

/**
 * Form SiCepat hanya menerima huruf, angka, spasi, koma, dan titik di kolom Alamat.
 * Karakter lain (/ - # ( ) dll.) diganti spasi, lalu spasi/koma ganda dirapikan.
 * Contoh: "JL. MAWAR NO.5 RT 04/RW 09 (DEPAN MASJID)" → "JL. MAWAR NO.5 RT 04 RW 09 DEPAN MASJID"
 */
fun cleanAddress(raw: String): String = raw
    .replace(Regex("[^A-Za-z0-9 ,.]"), " ")
    .replace(Regex("\\s+"), " ")
    .replace(Regex("\\s*,\\s*"), ", ")
    .replace(Regex("(,\\s*)+"), ", ")
    .replace(Regex("\\.{2,}"), ".")
    .trim(' ', ',')

/** "__KTP__" = kolom unggah KTP (tanpa label) di form SiCepat. */
val DOC_MAP = listOf(
    "__KTP__" to "Foto KTP",
    "KARTU KELUARGA" to "Foto KK",
    "BUKU TABUNGAN" to "Foto Rekening",
    "SIM" to "Foto SIM",
    "IJAZAH" to "Foto Ijazah",
)

class DocFile(val name: String, val mime: String, val bytes: ByteArray)

object KandidatApi {
    /** Cari kandidat berdasarkan No KTP (persis) atau teks (nama / sebagian KTP). */
    suspend fun search(s: KandidatSettings, ktp: String? = null, query: String? = null): List<Kandidat> {
        val j = get(s, mapOf("action" to "kandidat", "ktp" to ktp, "q" to query))
        val arr = j.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { Kandidat(it) }
    }

    /** Semua kandidat (Kandidat + Kandidat PTU) dalam bentuk ringkas → JSON mentah {cols, rows}. */
    suspend fun list(s: KandidatSettings): JSONObject =
        get(s, mapOf("action" to "kandidatList"), readTimeoutMs = 180_000)

    /** Ambil satu file foto kandidat dari Google Drive (lewat Apps Script). */
    suspend fun file(s: KandidatSettings, ktp: String, field: String): DocFile {
        val j = get(s, mapOf("action" to "file", "ktp" to ktp, "field" to field), readTimeoutMs = 120_000)
        val bytes = android.util.Base64.decode(j.getString("data"), android.util.Base64.DEFAULT)
        return DocFile(j.optString("name", "file"), j.optString("mime", "application/octet-stream"), bytes)
    }

    internal suspend fun get(s: KandidatSettings, params: Map<String, String?>, readTimeoutMs: Int = 60_000): JSONObject =
        withContext(Dispatchers.IO) {
            val query = buildString {
                append("token=").append(URLEncoder.encode(s.token, "UTF-8"))
                params.forEach { (k, v) -> if (!v.isNullOrBlank()) append("&").append(k).append("=").append(URLEncoder.encode(v, "UTF-8")) }
            }
            val sep = if (s.url.contains("?")) "&" else "?"
            var url = URL(s.url + sep + query)
            var conn: HttpURLConnection
            var hops = 0
            while (true) {
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000; readTimeout = readTimeoutMs; instanceFollowRedirects = false
                }
                val code = conn.responseCode
                if (code in 300..399 && hops++ < 5) {
                    url = URL(url, conn.getHeaderField("Location")); conn.disconnect(); continue
                }
                if (code !in 200..299) throw IllegalStateException("Apps Script membalas kode $code")
                break
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val j = runCatching { JSONObject(text) }.getOrElse {
                throw IllegalStateException("Balasan Apps Script bukan data. Periksa URL & deployment.")
            }
            if (!j.optBoolean("ok")) throw IllegalStateException(j.optString("error", "Apps Script menolak permintaan"))
            j
        }

    /** Perkecil foto (maks. 1600 px, JPEG) agar cepat diunggah & tidak melebihi batas ukuran form. */
    fun shrinkImage(doc: DocFile): DocFile {
        if (!doc.mime.startsWith("image/")) return doc
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(doc.bytes, 0, doc.bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 3200 || bounds.outHeight / sample > 3200) sample *= 2
            var bmp = android.graphics.BitmapFactory.decodeByteArray(doc.bytes, 0, doc.bytes.size,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return doc
            // putar sesuai EXIF (foto HP sering tersimpan miring)
            val rotation = runCatching {
                when (androidx.exifinterface.media.ExifInterface(java.io.ByteArrayInputStream(doc.bytes))
                    .getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                }
            }.getOrDefault(0f)
            val maxSide = 1600f
            val scale = minOf(1f, maxSide / maxOf(bmp.width, bmp.height))
            val m = android.graphics.Matrix().apply { if (scale < 1f) postScale(scale, scale); if (rotation != 0f) postRotate(rotation) }
            if (scale < 1f || rotation != 0f) bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
            val base = doc.name.substringBeforeLast('.', doc.name)
            if (out.size() < doc.bytes.size || rotation != 0f) DocFile("$base.jpg", "image/jpeg", out.toByteArray()) else doc
        } catch (e: Throwable) { doc }
    }
}


/** Satu baris di database kandidat (ringkas). */
class KandidatRow(cols: List<String>, val values: List<String>) {
    private val idx = cols.withIndex().associate { it.value to it.index }
    fun v(c: String) = idx[c]?.let { values.getOrNull(it) }.orEmpty()
    val sheet get() = v("Sheet")
    val timestampRaw get() = v("Timestamp")
    val time: java.time.LocalDateTime? = runCatching {
        java.time.LocalDateTime.parse(v("Timestamp"), java.time.format.DateTimeFormatter.ofPattern("M/d/yyyy H:mm:ss"))
    }.getOrNull()
    val source get() = v("Sumber Informasi")
    val recruiter get() = v("Nama Tim Persada")
    val platform get() = v("Platform")
    val position get() = v("Posisi").trim()
    val area1 get() = v("Area Penempatan 1").trim()
    val areas get() = listOf(v("Area Penempatan 1"), v("Area Penempatan 2"), v("Area Penempatan 3"))
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val ktp = v("NIK KTP").filter { it.isDigit() }
    val name get() = v("Nama lengkap").trim()
    val phone get() = v("Nomor whatsapp").filter { it.isDigit() || it == '+' }
    val email get() = v("Email")
    val city get() = v("Kota").trim()
    val searchText: String = values.joinToString(" ").lowercase()
}
