package com.sicepat.hrmonitor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit

/** Hasil cek satu foto + gambar kecil untuk ditampilkan. */
class CheckedDoc(val result: DocCheckResult, val preview: Bitmap?)

/** Memeriksa foto lampiran langsung di HP (ML Kit). Foto tidak dikirim ke layanan lain. */
object DocCheck {
    private const val OCR_SIDE = 2600
    private const val QUALITY_SIDE = 1000
    private const val PREVIEW_SIDE = 1200

    suspend fun check(ctx: Context, label: String, doc: DocFile, k: Kandidat): CheckedDoc = withContext(Dispatchers.Default) {
        val bmp = try { decode(ctx, doc) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            ?: return@withContext CheckedDoc(DocCheckResult(CheckLevel.BAD, listOf("file rusak atau bukan foto/PDF")), null)
        val preview = scaled(bmp, PREVIEW_SIDE)
        val result = try {
            val small = scaled(bmp, QUALITY_SIDE)
            val px = IntArray(small.width * small.height)
            small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
            for (i in px.indices) { val c = px[i]; px[i] = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 }
            val quality = DocRules.quality(px, small.width, small.height, maxOf(bmp.width, bmp.height))
            val expect = DocExpect(k.ktp, k.name, k.dob, k.kk, k.simNo, k.simType, k.simExp, k.bankAccount, k.bankOwner)
            val (text, rotated) = read(bmp, DocRules.kindOf(label))
            DocRules.evaluate(label, text, quality, expect, rotated)
        } catch (e: Exception) {
            DocCheckResult(CheckLevel.WARN, listOf("pemeriksaan otomatis gagal, cek foto secara manual"))
        }
        CheckedDoc(result, preview)
    }

    /** Baca tulisan; kalau jenis dokumennya tidak dikenali, coba foto diputar. */
    private fun read(bmp: Bitmap, kind: String): Pair<String, Boolean> {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            fun ocr(deg: Int) = Tasks.await(client.process(InputImage.fromBitmap(bmp, deg)), 40, TimeUnit.SECONDS).text
            fun best(t: String) = DocRules.scores(t).values.maxOrNull() ?: 0
            val first = ocr(0)
            if ((DocRules.scores(first)[kind] ?: 0) >= 2 || best(first) >= 5) return first to false
            var text = first; var rotated = false
            for (deg in intArrayOf(90, 270, 180)) {
                val t = ocr(deg)
                if (best(t) > best(text)) { text = t; rotated = true }
                if (best(text) >= 5) break
            }
            return text to rotated
        } finally { client.close() }
    }

    private fun decode(ctx: Context, doc: DocFile): Bitmap? {
        val b = doc.bytes
        if (b.size > 4 && String(b, 0, 4, Charsets.ISO_8859_1) == "%PDF") return pdfPage(ctx, b)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > OCR_SIDE * 2) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = runCatching {
            when (ExifInterface(ByteArrayInputStream(b)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
        }.getOrDefault(0f)
        val s = scaled(bmp, OCR_SIDE)
        return if (rotation == 0f) s else Bitmap.createBitmap(s, 0, 0, s.width, s.height, Matrix().apply { postRotate(rotation) }, true)
    }

    /** Halaman pertama PDF sebagai gambar. */
    private fun pdfPage(ctx: Context, bytes: ByteArray): Bitmap {
        val f = File.createTempFile("cek", ".pdf", ctx.cacheDir)
        try {
            f.writeBytes(bytes)
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    r.openPage(0).use { p ->
                        val s = 2000f / maxOf(p.width, p.height)
                        val bmp = Bitmap.createBitmap((p.width * s).toInt().coerceAtLeast(1), (p.height * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return bmp
                    }
                }
            }
        } finally { f.delete() }
    }

    private fun scaled(b: Bitmap, side: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= side) return b
        val s = side.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }
}
