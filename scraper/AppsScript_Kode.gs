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

      if (t.mode === 'append') {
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
