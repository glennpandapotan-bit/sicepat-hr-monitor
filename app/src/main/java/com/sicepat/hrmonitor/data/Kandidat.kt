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
        return JSONObject()
            .put("ktp", ktp).put("name", name).put("email", email).put("pob", pob).put("dob", dob)
            .put("gender", gender).put("marital", marital).put("maritalAlt", org.json.JSONArray(maritalAlt))
            .put("religion", religion).put("address", address).put("phone", phone)
            .put("simType", simType).put("simNo", simNo).put("simExp", simExp)
            .put("bank", bank).put("bankAlt", org.json.JSONArray(bankAlt)).put("bankAccount", bankAccount)
    }
}

object KandidatApi {
    /** Cari kandidat berdasarkan No KTP (persis) atau teks (nama / sebagian KTP). */
    suspend fun search(s: KandidatSettings, ktp: String? = null, query: String? = null): List<Kandidat> =
        withContext(Dispatchers.IO) {
            val params = buildString {
                append("action=kandidat&token=").append(URLEncoder.encode(s.token, "UTF-8"))
                if (!ktp.isNullOrBlank()) append("&ktp=").append(URLEncoder.encode(ktp, "UTF-8"))
                if (!query.isNullOrBlank()) append("&q=").append(URLEncoder.encode(query, "UTF-8"))
            }
            val sep = if (s.url.contains("?")) "&" else "?"
            var url = URL(s.url + sep + params)
            var conn: HttpURLConnection
            var hops = 0
            while (true) {
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000; readTimeout = 60_000; instanceFollowRedirects = false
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
            val arr = j.optJSONArray("results") ?: return@withContext emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { Kandidat(it) }
        }
}
