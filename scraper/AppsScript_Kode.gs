/**
 * Penerima data untuk Google Sheet "SiCepat HR Monitor - Data Otomatis".
 * Tempel di Sheet: Ekstensi → Apps Script → ganti isi Kode.gs dengan file ini → Simpan
 * → Terapkan (Deploy) → Deployment baru → Jenis: Aplikasi web
 *   - Jalankan sebagai: Saya
 *   - Yang memiliki akses: Siapa saja
 * Salin "URL aplikasi web" → simpan sebagai GitHub Secret SHEET_WEBHOOK_URL.
 *
 * TOKEN harus sama persis dengan GitHub Secret SHEET_TOKEN.
 */
const TOKEN = 'GANTI_DENGAN_TOKEN';

const SETTINGS_SHEET = 'Pengaturan';
const MAX_LOGIN_FAILS = 3;

function out_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

/** Lembar Pengaturan: B1 = JALAN / JEDA, B2 = jumlah gagal login berturut-turut */
function settings_() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let sh = ss.getSheetByName(SETTINGS_SHEET);
  if (!sh) {
    sh = ss.insertSheet(SETTINGS_SHEET);
    sh.getRange('A1:C3').setValues([
      ['Status script', 'JALAN', 'Ketik JEDA untuk menghentikan sementara, JALAN untuk melanjutkan'],
      ['Gagal login berturut-turut', 0, 'Otomatis JEDA setelah ' + MAX_LOGIN_FAILS + 'x gagal login (mencegah akun terkunci)'],
      ['Terakhir berhasil', '', ''],
    ]);
    sh.getRange('A1:A3').setFontWeight('bold');
    sh.autoResizeColumns(1, 3);
  }
  return sh;
}

/** Dipanggil script sebelum mulai: boleh jalan atau sedang dijeda? */
function doGet(e) {
  if (!e || !e.parameter || e.parameter.token !== TOKEN) return out_({ ok: false, error: 'token salah' });
  if (e.parameter.action === 'kandidat') return out_(kandidat_(e.parameter));
  if (e.parameter.action === 'file') return out_(kandidatFile_(e.parameter));
  if (e.parameter.action === 'kandidatList') return out_(kandidatList_());
  if (e.parameter.action === 'sheet') return out_(sheetData_(e.parameter));
  if (e.parameter.action === 'attDates') return out_(attDates_());
  if (e.parameter.action === 'resign') return out_(resign_(e.parameter));
  const sh = settings_();
  const status = String(sh.getRange('B1').getValue()).trim().toUpperCase();
  return out_({ ok: true, paused: status === 'JEDA' });
}

function doPost(e) {
  let body;
  try { body = JSON.parse(e.postData.contents); } catch (err) { return out_({ ok: false, error: 'JSON tidak valid' }); }
  if (body.token !== TOKEN) return out_({ ok: false, error: 'token salah' });

  const lock = LockService.getScriptLock();
  lock.waitLock(60000);
  try {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const st = settings_();
    const written = {};

    (body.tables || []).forEach(function (t) {
      const sh = ss.getSheetByName(t.sheet) || ss.insertSheet(t.sheet);
      const headers = t.headers || [];
      const width = headers.length;
      if (!width) return;
      const rows = (t.rows || []).map(function (r) {
        const row = r.slice(0, width);
        while (row.length < width) row.push('');
        return row;
      });

      if (t.mode === 'upsert') {
        // Ganti baris yang kolom kuncinya (mis. TANGGAL) ada di t.keys, simpan baris lain (riwayat)
        const keyIdx = headers.indexOf(t.key);
        const drop = {};
        (t.keys || []).forEach(function (k) { drop[String(k)] = 1; });
        let keep = [];
        if (sh.getLastRow() > 1 && keyIdx >= 0) {
          keep = sh.getRange(2, 1, sh.getLastRow() - 1, width).getDisplayValues()
            .filter(function (r) { return !drop[String(r[keyIdx])]; });
        }
        const all = [headers].concat(keep).concat(rows);
        sh.clearContents();
        ensureSize_(sh, all.length, width);
        const rng = sh.getRange(1, 1, all.length, width);
        rng.setNumberFormat('@');          // simpan sebagai teks (tanggal tidak diubah Sheets)
        rng.setValues(all);
        sh.getRange(1, 1, 1, width).setFontWeight('bold').setBackground('#FDECEF');
      } else if (t.mode === 'append') {
        if (sh.getLastRow() === 0) {
          sh.appendRow(headers);
          sh.getRange(1, 1, 1, width).setFontWeight('bold').setBackground('#FDECEF');
        }
        if (rows.length) {
          ensureSize_(sh, sh.getLastRow() + rows.length, width);
          sh.getRange(sh.getLastRow() + 1, 1, rows.length, width).setValues(rows);
        }
      } else {
        const all = [headers].concat(rows);
        sh.clearContents();
        ensureSize_(sh, all.length, width);
        sh.getRange(1, 1, all.length, width).setValues(all);
        sh.getRange(1, 1, 1, width).setFontWeight('bold').setBackground('#FDECEF');
      }
      written[t.sheet] = rows.length;
    });

    // Catat gagal login → jeda otomatis supaya akun tidak terkunci
    if (body.login_failed) {
      const n = Number(st.getRange('B2').getValue() || 0) + 1;
      st.getRange('B2').setValue(n);
      if (n >= MAX_LOGIN_FAILS) st.getRange('B1').setValue('JEDA');
    } else if (body.success) {
      st.getRange('B2').setValue(0);
      st.getRange('B3').setValue(new Date());
    }

    return out_({ ok: true, written: written });
  } finally {
    lock.releaseLock();
  }
}

function ensureSize_(sh, rows, cols) {
  if (sh.getMaxRows() < rows) sh.insertRowsAfter(sh.getMaxRows(), rows - sh.getMaxRows());
  if (sh.getMaxColumns() < cols) sh.insertColumnsAfter(sh.getMaxColumns(), cols - sh.getMaxColumns());
}

// ---------------------------------------------------------------- Pencarian kandidat (Form Respon)
const KANDIDAT_SHEET_ID = '15WX1EzaBRyl_Dq2PptVkeh7HN8BG1DyDPM-lw0cldoc';
const KANDIDAT_TABS = ['Kandidat', 'Kandidat PTU'];

/** ?action=kandidat&ktp=16digit  atau  &q=nama/sebagian KTP  → data kandidat terbaru. */
function kandidat_(p) {
  const ktp = String(p.ktp || '').replace(/\D/g, '');
  const q = String(p.q || '').trim().toLowerCase();
  if (!ktp && q.length < 3) return { ok: true, count: 0, results: [] };
  const ss = SpreadsheetApp.openById(KANDIDAT_SHEET_ID);
  const results = [];
  KANDIDAT_TABS.forEach(function (name) {
    const sh = ss.getSheetByName(name);
    if (!sh) return;
    const data = sh.getDataRange().getDisplayValues();
    if (data.length < 2) return;
    const head = data[0].map(function (h) { return String(h).trim(); });
    const seen = {};
    const keys = head.map(function (h) { seen[h] = (seen[h] || 0) + 1; return seen[h] > 1 ? h + ' ' + seen[h] : h; });
    const iKtp = head.indexOf('NIK KTP');
    const iName = head.indexOf('Nama lengkap');
    let found = 0;
    for (let r = data.length - 1; r >= 1; r--) {           // terbaru dulu
      const row = data[r];
      const k = String(row[iKtp] || '').replace(/\D/g, '');
      const nm = String(row[iName] || '').toLowerCase();
      const match = ktp ? k === ktp : (nm.indexOf(q) >= 0 || (q.replace(/\D/g, '').length >= 4 && k.indexOf(q.replace(/\D/g, '')) >= 0));
      if (!match) continue;
      const o = { _sheet: name, _row: r + 1 };
      keys.forEach(function (key, i) { o[key] = row[i]; });
      results.push(o);
      found++;
      if (ktp || found >= 15) break;                        // per KTP: ambil baris terbaru saja
    }
  });
  return { ok: true, count: results.length, results: results };
}

// ---------------------------------------------------------------- File foto kandidat (Google Drive)
const KANDIDAT_FILE_FIELDS = ['Foto Selfie', 'Foto KTP', 'Foto KK', 'Foto SIM', 'Foto NPWP', 'Foto Rekening',
  'Foto Ijazah', 'Foto CV/resume', 'Foto PKM/SPKM'];

/** ?action=file&ktp=...&field=Foto KTP → isi file (base64). Hanya file yang tercantum di baris kandidat tsb. */
function kandidatFile_(p) {
  const field = String(p.field || '');
  if (KANDIDAT_FILE_FIELDS.indexOf(field) < 0) return { ok: false, error: 'kolom tidak dikenal' };
  const found = kandidat_({ ktp: p.ktp }).results;
  const row = found.filter(function (r) { return String(r[field] || '').trim(); })[0];
  if (!row) return { ok: false, error: 'tidak ada file ' + field };
  const url = String(row[field]).trim().split(/[\s,]+/)[0];
  let blob, name;
  if (url.indexOf('drive.google.com') >= 0 || /^[-\w]{25,}$/.test(url)) {
    // File Google Drive (Form Respon tab Kandidat)
    const m = url.match(/(?:\/d\/|id=)([-\w]{25,})/) || url.match(/([-\w]{25,})/);
    if (!m) return { ok: false, error: 'link Drive tidak dikenali' };
    const f = DriveApp.getFileById(m[1]);
    blob = f.getBlob(); name = f.getName();
  } else if (/^https?:\/\//i.test(url)) {
    // Link lain, mis. https://cdn.perisaiku.id/t/XXXX (tab Kandidat PTU)
    const r = UrlFetchApp.fetch(url, { followRedirects: true, muteHttpExceptions: true });
    if (r.getResponseCode() >= 300) return { ok: false, error: 'gagal unduh (' + r.getResponseCode() + ')' };
    blob = r.getBlob();
    const type = String(blob.getContentType() || '');
    const ext = type.indexOf('png') >= 0 ? '.png' : type.indexOf('pdf') >= 0 ? '.pdf' : '.jpg';
    name = field.replace('Foto ', '').replace(/\W+/g, '_') + '_' + String(p.ktp || '') + ext;
  } else {
    return { ok: false, error: 'link file tidak dikenali' };
  }
  const bytes = blob.getBytes();
  if (bytes.length > 20 * 1024 * 1024) return { ok: false, error: 'file terlalu besar' };
  return { ok: true, name: name, mime: blob.getContentType() || 'application/octet-stream', data: Utilities.base64Encode(bytes) };
}

/** Jalankan sekali dari editor untuk memberi izin mengunduh foto dari link luar (cdn.perisaiku.id). */
function izinkanAksesLink() {
  Logger.log(UrlFetchApp.fetch('https://cdn.perisaiku.id/', { muteHttpExceptions: true }).getResponseCode());
}

/** Jalankan sekali dari editor untuk memberi izin membaca file foto di Google Drive. */
function izinkanAksesDrive() {
  Logger.log(DriveApp.getRootFolder().getName());
}

// ---------------------------------------------------------------- Daftar semua kandidat (database di aplikasi)
const KANDIDAT_LIST_COLS = ['Timestamp', 'Sumber Informasi', 'Nama Tim Persada', 'Platform', 'Posisi',
  'Area Penempatan 1', 'Area Penempatan 2', 'Area Penempatan 3', 'NIK KTP', 'Tipe Sim', 'Nama lengkap', 'Email',
  'Tanggal lahir', 'Jenis kelamin', 'Kota', 'Nomor whatsapp', 'Bank', 'Pendidikan terakhir'];

/** ?action=kandidatList → semua baris Kandidat + Kandidat PTU (kolom ringkas). */
function kandidatList_() {
  const ss = SpreadsheetApp.openById(KANDIDAT_SHEET_ID);
  const rows = [];
  KANDIDAT_TABS.forEach(function (name) {
    const sh = ss.getSheetByName(name);
    if (!sh) return;
    const data = sh.getDataRange().getDisplayValues();
    if (data.length < 2) return;
    const head = data[0].map(function (h) { return String(h).trim(); });
    const idx = KANDIDAT_LIST_COLS.map(function (c) { return head.indexOf(c); });
    for (let r = 1; r < data.length; r++) {
      const row = data[r];
      const vals = idx.map(function (i) { return i >= 0 ? String(row[i]).trim() : ''; });
      if (!vals.join('')) continue;
      rows.push([name].concat(vals));
    }
  });
  return { ok: true, cols: ['Sheet'].concat(KANDIDAT_LIST_COLS), rows: rows };
}

// ---------------------------------------------------------------- Data untuk website (baca tab Sheet ini)
const WEB_SHEETS = ['Dashboard', 'FPTK', 'Karyawan OS', 'Kehadiran', 'Log'];

/** ?action=sheet&name=FPTK → {cols, rows} isi satu tab (teks seperti yang tampil). */
function sheetData_(p) {
  const name = String(p.name || '');
  if (WEB_SHEETS.indexOf(name) < 0) return { ok: false, error: 'tab tidak dikenal' };
  const sh = SpreadsheetApp.getActiveSpreadsheet().getSheetByName(name);
  if (!sh || sh.getLastRow() < 1) return { ok: true, cols: [], rows: [] };
  const v = sh.getDataRange().getDisplayValues();
  return { ok: true, cols: v[0], rows: v.slice(1).filter(function (r) { return r.join('') !== ''; }),
           updated: sh.getParent().getLastUpdated ? String(sh.getParent().getLastUpdated()) : '' };
}

/** ?action=attDates → daftar tanggal yang sudah ada di tab Kehadiran (untuk script sinkron). */
function attDates_() {
  const sh = SpreadsheetApp.getActiveSpreadsheet().getSheetByName('Kehadiran');
  if (!sh || sh.getLastRow() < 2) return { ok: true, dates: [] };
  const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getDisplayValues()[0];
  const i = head.indexOf('TANGGAL');
  if (i < 0) return { ok: true, dates: [] };
  const vals = sh.getRange(2, i + 1, sh.getLastRow() - 1, 1).getDisplayValues();
  const seen = {};
  vals.forEach(function (r) { if (r[0]) seen[r[0]] = 1; });
  return { ok: true, dates: Object.keys(seen) };
}

// ---------------------------------------------------------------- Status penonaktifan (Spreadsheet "Hasil dari Spreadsheet Form", tab Resign)
// Kolom P "Status Keterangan": Done = NIK sudah dinonaktifkan, Reject = ditolak, kosong/Pilih = belum diproses.
const RESIGN_SS_ID = '1aLTaJLez5tVLL0AVwi3D8G-9nfpreHxtHm0bkeVD1gQ';
const RESIGN_TAB = 'Resign';
const RESIGN_RECENT_ROWS = 4000; // ± 4 bulan terakhir

function resignSheet_() { return SpreadsheetApp.openById(RESIGN_SS_ID).getSheetByName(RESIGN_TAB); }

/** Kolom yang dikirim: Waktu, Wilayah, NIK, Nama, Jenis, Tgl Resign, Alasan, Jabatan, Kategori, Status */
function resignRow_(r) {
  return [r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[12], r[13], r[15] === 'Pilih' ? '' : r[15]];
}

/**
 * ?action=resign            → pengajuan terbaru (± 4 bulan)
 * ?action=resign&nik=A,B,C  → pengajuan terakhir untuk NIK tersebut (di seluruh sheet)
 */
function resign_(p) {
  const sh = resignSheet_();
  if (!sh) return { ok: false, error: 'tab Resign tidak ditemukan' };
  const cols = ['Waktu', 'Wilayah', 'NIK', 'Nama', 'Jenis', 'Tanggal Resign', 'Alasan', 'Jabatan', 'Kategori', 'Status'];
  // Kolom P berisi "Pilih" sampai bawah, jadi baris data terakhir dicari dari kolom A (Timestamp)
  const colA = sh.getRange(1, 1, sh.getLastRow(), 1).getValues();
  let last = colA.length;
  while (last > 2 && colA[last - 1][0] === '') last--;
  if (last < 3) return { ok: true, cols: cols, rows: [] };
  if (p.nik) {
    const niks = String(p.nik).split(',').map(function (s) { return s.trim(); }).filter(String).slice(0, 100);
    const rows = [];
    niks.forEach(function (nik) {
      const hits = sh.getRange(3, 3, Math.max(1, last - 2), 1).createTextFinder(nik).matchEntireCell(true).findAll();
      if (!hits.length) return;
      const r = hits[hits.length - 1].getRow();
      rows.push(resignRow_(sh.getRange(r, 1, 1, 16).getDisplayValues()[0]));
    });
    return { ok: true, cols: cols, rows: rows };
  }
  const start = Math.max(3, last - RESIGN_RECENT_ROWS + 1);
  const v = sh.getRange(start, 1, last - start + 1, 16).getDisplayValues();
  return { ok: true, cols: cols, rows: v.filter(function (r) { return r[0] && r[2]; }).map(resignRow_) };
}
