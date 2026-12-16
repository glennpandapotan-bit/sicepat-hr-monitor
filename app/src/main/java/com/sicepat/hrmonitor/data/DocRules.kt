package com.sicepat.hrmonitor.data

import java.time.LocalDate

/**
 * Aturan pemeriksaan foto lampiran. Berkas ini sengaja tanpa kelas Android supaya mudah diuji.
 * Hasilnya hanya peringatan; keputusan memakai foto tetap di tangan pengguna.
 */
enum class CheckLevel { OK, WARN, BAD }

class DocCheckResult(val level: CheckLevel, val notes: List<String>) {
    val icon get() = when (level) { CheckLevel.OK -> "✅"; CheckLevel.WARN -> "⚠️"; CheckLevel.BAD -> "❌" }
    val summary get() = notes.joinToString("; ")
}

/** Data kandidat yang dicocokkan dengan tulisan di foto. */
class DocExpect(
    val ktp: String, val name: String, val dob: String, val kk: String,
    val simNo: String, val simType: String, val simExp: String,
    val bankAccount: String, val bankOwner: String,
)

/** Ukuran mutu gambar. */
class ImageQuality(val sharpness: Double, val brightness: Double, val glare: Double, val longSide: Int)

object DocRules {
    // Ambang mutu gambar — sesuaikan di sini bila peringatan terlalu sering / terlalu jarang muncul.
    const val BLUR_BAD = 60.0
    const val BLUR_WARN = 150.0
    const val DARK = 55.0
    const val GLARE = 0.12
    const val MIN_SIDE = 600

    private val KINDS: Map<String, List<Pair<String, Int>>> = mapOf(
        "KTP" to listOf("BERLAKU HINGGA" to 3, "SEUMUR HIDUP" to 3, "TEMPAT TGL LAHIR" to 2, "KEL DESA" to 2, "GOL DARAH" to 2,
            "KEWARGANEGARAAN" to 1, "STATUS PERKAWINAN" to 1, "NIK" to 1, "AGAMA" to 1, "KECAMATAN" to 1, "PROVINSI" to 1),
        "Kartu Keluarga" to listOf("KARTU KELUARGA" to 5, "KEPALA KELUARGA" to 4, "STATUS HUBUNGAN" to 3, "NAMA LENGKAP" to 1,
            "PENDIDIKAN" to 1, "KEWARGANEGARAAN" to 1, "NAMA ORANG TUA" to 2, "KECAMATAN" to 1),
        "SIM" to listOf("SURAT IZIN MENGEMUDI" to 5, "DRIVING LICENSE" to 5, "DRIVING LICENCE" to 5, "KEPOLISIAN" to 2,
            "POLDA" to 2, "POLRES" to 2, "SATPAS" to 3, "SIM" to 2),
        "Buku Tabungan" to listOf("TABUNGAN" to 3, "REKENING" to 3, "NO REK" to 3, "NOREK" to 3, "SALDO" to 2, "NASABAH" to 2,
            "BANK" to 2, "CABANG" to 1, "SEABANK" to 3, "BCA" to 2, "BRI" to 2, "BNI" to 2, "MANDIRI" to 2, "BRITAMA" to 3, "SIMPEDES" to 3,
            "TAHAPAN" to 3, "JAGO" to 2, "BSI" to 2, "BTN" to 2, "DANA" to 1),
        "Ijazah" to listOf("IJAZAH" to 5, "SURAT KETERANGAN LULUS" to 5, "LULUS" to 2, "SEKOLAH" to 2, "UNIVERSITAS" to 2,
            "KEMENTERIAN PENDIDIKAN" to 2, "NOMOR INDUK SISWA" to 3, "PESERTA UJIAN" to 2, "KEPALA SEKOLAH" to 3, "PENDIDIKAN" to 1, "IJAZAH PAKET" to 3),
    )

    /** Kolom form → jenis dokumen yang seharusnya. */
    fun kindOf(label: String) = when (label) {
        "__KTP__", "SURAT PERNYATAAN SIM" -> "KTP"
        "KARTU KELUARGA" -> "Kartu Keluarga"
        "BUKU TABUNGAN" -> "Buku Tabungan"
        "SIM" -> "SIM"
        "IJAZAH" -> "Ijazah"
        else -> label
    }

    private fun norm(s: String) = s.uppercase().replace(Regex("[^A-Z0-9]+"), " ").trim()

    fun scores(text: String): Map<String, Int> {
        val t = " " + norm(text) + " "
        return KINDS.mapValues { (_, words) -> words.sumOf { (w, p) -> if (t.contains(" $w ")) p else 0 } }
    }

    /** Huruf yang sering tertukar dengan angka saat dibaca dari foto. */
    private fun asDigits(s: String) = s.uppercase().map {
        when (it) { 'O', 'D', 'Q' -> '0'; 'I', 'L', '|', '!' -> '1'; 'Z' -> '2'; 'S' -> '5'; 'G' -> '6'; 'B' -> '8'; else -> it }
    }.joinToString("")

    enum class Num { MATCH, NEAR, NONE }

    /** Cari nomor di teks; NEAR = beda 1–2 angka (bisa salah baca, bisa salah ketik). */
    fun findNumber(text: String, expected: String): Num {
        val want = expected.filter { it.isDigit() }
        if (want.length < 6) return Num.NONE
        var near = false
        for (line in text.lines()) {
            for (run in Regex("[0-9][0-9 .\\-/]*").findAll(asDigits(line)).map { m -> m.value.filter { it.isDigit() } }) {
                if (run.contains(want)) return Num.MATCH
                for (i in 0..(run.length - want.length)) {
                    if (want.indices.count { run[i + it] != want[it] } <= 2) near = true
                }
            }
        }
        return if (near) Num.NEAR else Num.NONE
    }

    /** Nomor 16 angka yang terbaca jelas (tanpa tebakan huruf→angka). */
    private fun clear16(text: String) =
        text.lines().mapNotNull { l -> Regex("(?<![0-9])[0-9]{16}(?![0-9])").find(l.replace(" ", ""))?.value }

    fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    /** Nama dianggap cocok bila ≥ 60% katanya terbaca (toleran salah baca 1–2 huruf & singkatan). */
    fun nameFound(text: String, name: String): Boolean {
        val want = norm(name).split(" ").filter { it.length >= 3 }.ifEmpty { norm(name).split(" ").filter { it.isNotEmpty() } }
        if (want.isEmpty()) return false
        val words = norm(text).split(" ").filter { it.isNotEmpty() }
        val glued = words.joinToString("")
        val hit = want.count { w ->
            (w.length >= 5 && glued.contains(w)) || words.any { x ->
                x == w || (w.length >= 4 && distance(x, w) <= if (w.length >= 8) 2 else 1)
            }
        }
        return hit >= Math.ceil(want.size * 0.6).toInt()
    }

    /** Tanggal hari-bulan-tahun (atau tahun-bulan-hari), sama seperti pengisi form. */
    fun parseDate(raw: String): LocalDate? {
        val s = raw.trim()
        Regex("^(\\d{1,2})[-/. ](\\d{1,2})[-/. ](\\d{4})").find(s)?.destructured?.let { (d, m, y) ->
            return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
        }
        Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})").find(s)?.destructured?.let { (y, m, d) ->
            return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
        }
        return null
    }

    fun datesIn(text: String): List<LocalDate> =
        Regex("(?<!\\d)\\d{1,2} ?[-/. ] ?\\d{1,2} ?[-/. ] ?\\d{4}(?!\\d)").findAll(text.lines().joinToString("\n") { asDigits(it) })
            .mapNotNull { parseDate(it.value.replace(Regex(" ?[-/. ] ?"), "-")) }.toList()

    private fun show(d: LocalDate) = "%02d-%02d-%d".format(d.dayOfMonth, d.monthValue, d.year)

    /** Jenis SIM di foto; huruf "A" berdiri sendiri diabaikan karena bisa berarti golongan darah. */
    private fun simTypeIn(text: String): String? {
        val lines = text.lines().map { norm(it) }
        lines.forEach { l -> Regex("\\bSIM (A|B1|B2|B II|B I|C|D)\\b").find(l)?.let { return simNorm(it.groupValues[1]) } }
        return lines.firstOrNull { it in setOf("C", "B I", "B II", "B1", "B2") }?.let { simNorm(it) }
    }
    private fun simNorm(s: String) = norm(s).removePrefix("SIM").replace(" ", "").replace("UMUM", "").replace("BII", "B2").replace("BI", "B1")

    /** Keputusan akhir untuk satu foto. [text] = hasil baca tulisan; [rotated] = foto harus diputar dulu agar terbaca. */
    fun evaluate(label: String, text: String, q: ImageQuality, e: DocExpect, rotated: Boolean = false, today: LocalDate = LocalDate.now()): DocCheckResult {
        var level = CheckLevel.OK
        val notes = mutableListOf<String>()
        fun add(l: CheckLevel, n: String) { if (l > level) level = l; notes += n }

        val kind = kindOf(label)
        val sc = scores(text)
        val mine = sc[kind] ?: 0
        val other = sc.filterKeys { it != kind }.maxByOrNull { it.value }
        val numberOk = when (kind) {
            "KTP" -> findNumber(text, e.ktp) == Num.MATCH
            "Kartu Keluarga" -> findNumber(text, e.kk) == Num.MATCH
            "SIM" -> findNumber(text, e.simNo) == Num.MATCH
            "Buku Tabungan" -> findNumber(text, e.bankAccount) == Num.MATCH
            else -> false
        }
        val letters = text.count { it.isLetterOrDigit() }

        // 1. Jenis dokumen
        val wrongKind = other != null && other.value >= 5 && other.value >= mine + 3 && !(kind == "Buku Tabungan" && numberOk)
        if (wrongKind) {
            add(CheckLevel.BAD, "sepertinya foto ${other!!.key}, bukan $kind")
        } else if (letters < 15) {
            add(CheckLevel.WARN, "tulisan di foto tidak terbaca, pastikan ini foto $kind")
        } else if (mine < 2 && !numberOk) {
            add(CheckLevel.WARN, "tidak bisa dipastikan ini foto $kind")
        }

        // 2. Isi dokumen
        if (!wrongKind && letters >= 15) when (kind) {
            "KTP" -> {
                when (findNumber(text, e.ktp)) {
                    Num.MATCH -> notes += "NIK cocok"
                    Num.NEAR -> add(CheckLevel.WARN, "NIK mirip tetapi ada 1–2 angka berbeda, cek lagi")
                    Num.NONE -> if (clear16(text).isNotEmpty()) add(CheckLevel.BAD, "NIK di foto berbeda dengan data form")
                        else add(CheckLevel.WARN, "NIK tidak terbaca")
                }
                if (nameFound(text, e.name)) notes += "nama cocok" else add(CheckLevel.WARN, "nama tidak terbaca atau berbeda")
                val dob = parseDate(e.dob)
                val dates = datesIn(text)
                if (dob != null && dates.isNotEmpty()) {
                    if (dob in dates) notes += "tanggal lahir cocok"
                    else add(CheckLevel.WARN, "tanggal lahir ${show(dob)} tidak ditemukan di foto")
                } else if (dob != null) add(CheckLevel.WARN, "tanggal lahir tidak terbaca")
            }
            "Kartu Keluarga" -> {
                if (e.kk.count { it.isDigit() } >= 6) when (findNumber(text, e.kk)) {
                    Num.MATCH -> notes += "No KK cocok"
                    Num.NEAR -> add(CheckLevel.WARN, "No KK mirip tetapi ada 1–2 angka berbeda, cek lagi")
                    Num.NONE -> add(CheckLevel.WARN, "No KK tidak terbaca atau berbeda")
                }
                if (nameFound(text, e.name) || findNumber(text, e.ktp) == Num.MATCH) notes += "kandidat tercantum"
                else add(CheckLevel.WARN, "nama kandidat tidak ditemukan di KK")
            }
            "SIM" -> {
                if (e.simNo.count { it.isDigit() } >= 6) when (findNumber(text, e.simNo)) {
                    Num.MATCH -> notes += "No SIM cocok"
                    Num.NEAR -> add(CheckLevel.WARN, "No SIM mirip tetapi ada 1–2 angka berbeda, cek lagi")
                    Num.NONE -> add(CheckLevel.WARN, "No SIM tidak terbaca atau berbeda")
                }
                if (nameFound(text, e.name)) notes += "nama cocok" else add(CheckLevel.WARN, "nama tidak terbaca atau berbeda")
                val want = simNorm(e.simType); val got = simTypeIn(text)
                if (want.isNotEmpty() && got != null && got != want) add(CheckLevel.WARN, "jenis SIM di foto $got, di data $want")
                if (parseDate(e.simExp) == null) datesIn(text).maxOrNull()?.let {
                    if (it.year >= 2015 && it < today) add(CheckLevel.WARN, "SIM mungkin sudah kedaluwarsa (${show(it)})")
                }
            }
            "Buku Tabungan" -> {
                if (e.bankAccount.length >= 6) when (findNumber(text, e.bankAccount)) {
                    Num.MATCH -> notes += "nomor rekening cocok"
                    Num.NEAR -> add(CheckLevel.WARN, "nomor rekening mirip tetapi ada 1–2 angka berbeda, cek lagi")
                    Num.NONE -> add(CheckLevel.WARN, "nomor rekening tidak terbaca atau berbeda")
                }
                if (nameFound(text, e.bankOwner.ifBlank { e.name })) notes += "nama pemilik cocok"
                else add(CheckLevel.WARN, "nama pemilik rekening tidak terbaca atau berbeda")
            }
            "Ijazah" -> if (nameFound(text, e.name)) notes += "nama cocok" else add(CheckLevel.WARN, "nama tidak terbaca atau berbeda")
        }
        if (kind == "SIM") parseDate(e.simExp)?.let {
            if (it < today) add(CheckLevel.BAD, "SIM sudah kedaluwarsa (${show(it)})")
        }

        // 3. Mutu gambar. Jika nomor penting terbaca cocok, foto jelas cukup terbaca → blur ringan cukup jadi catatan.
        val score = q.sharpness.toInt()
        when {
            q.sharpness < BLUR_BAD -> add(if (numberOk) CheckLevel.WARN else CheckLevel.BAD, "foto blur (ketajaman $score)")
            q.sharpness < BLUR_WARN -> if (numberOk) notes += "agak blur tetapi terbaca" else add(CheckLevel.WARN, "foto agak blur (ketajaman $score)")
        }
        if (q.brightness < DARK) add(CheckLevel.WARN, "foto terlalu gelap")
        if (q.glare > GLARE && kind in setOf("KTP", "SIM")) add(CheckLevel.WARN, "ada pantulan cahaya / silau")
        if (q.longSide < MIN_SIDE) add(CheckLevel.WARN, "ukuran foto terlalu kecil (${q.longSide} px)")
        if (rotated) notes += "foto miring / terbalik"
        if (label == "SURAT PERNYATAAN SIM") add(CheckLevel.WARN, "memakai foto KTP, bukan surat pernyataan")
        return DocCheckResult(level, notes)
    }

    /**
     * Ukur mutu dari gambar abu-abu (0..255). Ketajaman = varians Laplacian per petak, diambil petak
     * ke-90% supaya latar polos (meja, dinding) tidak membuat foto yang tajam dianggap blur.
     */
    fun quality(gray: IntArray, w: Int, h: Int, longSide: Int): ImageQuality {
        val n = 8
        val vars = ArrayList<Double>()
        for (ty in 0 until n) for (tx in 0 until n) {
            val x0 = maxOf(1, tx * w / n); val x1 = minOf(w - 1, (tx + 1) * w / n)
            val y0 = maxOf(1, ty * h / n); val y1 = minOf(h - 1, (ty + 1) * h / n)
            var s = 0.0; var s2 = 0.0; var c = 0
            for (y in y0 until y1) for (x in x0 until x1) {
                val i = y * w + x
                val l = (4 * gray[i] - gray[i - 1] - gray[i + 1] - gray[i - w] - gray[i + w]).toDouble()
                s += l; s2 += l * l; c++
            }
            if (c > 0) vars += s2 / c - (s / c) * (s / c)
        }
        vars.sort()
        val total = maxOf(1, gray.size)
        return ImageQuality(
            sharpness = if (vars.isEmpty()) 0.0 else vars[(vars.size * 9 / 10).coerceAtMost(vars.size - 1)],
            brightness = gray.sumOf { it.toLong() }.toDouble() / total,
            glare = gray.count { it >= 252 }.toDouble() / total,
            longSide = longSide,
        )
    }
}
