# SiCepat HR Monitor (Android)

Aplikasi Android untuk monitoring hr-external.sicepat.com.

**Dashboard versi HP** (tab pertama): ringkasan FPTK, karyawan join, request man power,
replacement, dan status Sunfish, dengan peringatan bila ada karyawan yang belum terdaftar
di Sunfish atau belum di-input. Angkanya diambil dari halaman dashboard asli yang dimuat
di latar belakang memakai login Anda sendiri — aplikasi tidak menyimpan password/token.
Tampilan ada di `app/src/main/assets/dashboard.html`.

| Tab bawah   | Isi                    |
|-------------|------------------------|
| Dashboard   | dashboard versi HP     |
| Kehadiran   | /report-attendance     |
| FPTK        | /fptk/list             |
| Input MP    | /input-employee/list   |

Menu ⋮ di kanan atas: Report FPTK, Report Karyawan, Karyawan Inactive, Buka di browser.
Tombol ⟳ untuk memuat ulang.

Fitur: login tersimpan (tidak perlu login ulang), upload file, tombol "Export Report"
menyimpan file ke folder **Download** HP, tombol kembali HP berfungsi seperti di browser.

## Refresh otomatis
Di bagian atas dashboard pilih **Otomatis: tiap 1 / 5 / 15 / 30 menit** (bawaan 5 menit) atau Mati.
Refresh hanya berjalan saat aplikasi terbuka di tab Dashboard. Saat aplikasi dibuka lagi
setelah ditinggal, data langsung diperbarui.

## Cek foto lampiran otomatis
Saat **Isi dari Form Respon**, tiap foto diperiksa di HP (Google ML Kit, foto tidak dikirim ke layanan AI):
blur/gelap/silau/terlalu kecil, jenis dokumen, dan kecocokan data (NIK, nama, tanggal lahir, No KK, SIM, rekening).
Hasilnya ✅ / ⚠️ / ❌ dengan pilihan **Tetap pakai**, **Ganti foto**, atau **Lewati**. Aplikasi hanya memberi peringatan.
Ambang blur dapat diubah di `data/DocRules.kt` (`BLUR_BAD`, `BLUR_WARN`).

## Download APK (dibuat otomatis oleh GitHub)
Setiap ada perubahan di branch `main`, GitHub Actions membuat APK baru.
Unduh versi terbaru dari halaman **Releases** repo ini → `SicepatHR-Monitor.apk`.

Supaya APK baru bisa di-install menimpa versi lama (tanpa uninstall), isi sekali
**Settings → Secrets and variables → Actions → New repository secret**:
- Nama: `KEYSTORE_BASE64` — isi: teks dari file `KEYSTORE_BASE64.txt` (simpan file kunci ini baik-baik, jangan dibagikan).

## Cara membuat APK sendiri (opsional, Android Studio)

1. Install **Android Studio** (gratis): https://developer.android.com/studio
2. Ekstrak zip ini, lalu di Android Studio pilih **File → Open** → folder `SicepatHR`.
3. Tunggu proses "Gradle Sync" selesai (pertama kali butuh internet, beberapa menit).
   Jika diminta membuat Gradle wrapper atau meng-upgrade, pilih OK.
4. Menu **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
5. Klik **locate** pada notifikasi → file `app-debug.apk`
   (ada di `app/build/outputs/apk/debug/`).
6. Kirim APK ke HP (WhatsApp/Drive/kabel), buka, izinkan "Instal dari sumber tidak dikenal".

Atau langsung jalankan ke HP: sambungkan HP dengan kabel USB (aktifkan *USB debugging*),
lalu klik tombol ▶ Run.

Minimal Android 10.

## Mengubah menu
Alamat halaman ada di `app/src/main/java/com/sicepat/hrmonitor/MainActivity.kt`
pada bagian `PAGES`. Nama tab ada di `app/src/main/res/menu/bottom_nav.xml`.

---

# Script sinkron ke Google Sheet (GitHub Actions, tiap 15 menit)

Folder `scraper/` berisi script Python (Playwright) yang login ke hr-external.sicepat.com,
lalu mengirim data ke Google Sheet:

| Tab Sheet            | Isi                                             | Cara tulis          |
|----------------------|-------------------------------------------------|---------------------|
| Dashboard            | angka dashboard (FPTK, karyawan, Sunfish)       | tambah 1 baris/jalan (riwayat) |
| Kehadiran Hari Ini   | Report Kehadiran tanggal hari ini (WIB)         | ditimpa             |
| FPTK                 | Daftar FPTK - OS, semua halaman                 | ditimpa             |
| Karyawan OS          | Daftar Karyawan - OS, semua halaman             | ditimpa             |
| Log                  | status tiap jalan                               | tambah 1 baris/jalan |
| Pengaturan           | B1 = JALAN / JEDA                               | —                   |

**Keamanan**
- Repo ini publik → script tidak mencetak data/angka/error lengkap ke log Actions; detail ada di tab Log.
- Penyamaran data pribadi saat ini DIMATIKAN (`MASK_PII: "false"`): data ditulis apa adanya.
  Aktifkan lagi dengan `MASK_PII: "true"` di `.github/workflows/sync-sheet.yml`.
- Setelah 3x gagal login berturut-turut, script berhenti sendiri (Pengaturan!B1 = JEDA) agar akun
  tidak terkunci. Ubah kembali ke JALAN setelah password diperbaiki.

**Setup (sekali)**
1. Google Sheet → Ekstensi → Apps Script → tempel `AppsScript_Kode.gs` (versi berisi token) → Simpan.
2. Terapkan → Deployment baru → Aplikasi web → Jalankan sebagai: Saya, Akses: Siapa saja → Terapkan → izinkan.
3. GitHub repo → Settings → Secrets and variables → Actions → tambahkan:
   `SICEPAT_USERNAME`, `SICEPAT_PASSWORD`, `SHEET_WEBHOOK_URL` (URL aplikasi web), `SHEET_TOKEN`.
4. Actions → "Sinkron ke Google Sheet" → Run workflow untuk uji coba.
