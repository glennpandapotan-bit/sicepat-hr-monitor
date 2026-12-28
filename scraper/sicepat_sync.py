"""
Sinkron data hr-external.sicepat.com → Google Sheet.

Dijalankan oleh GitHub Actions setiap 15 menit. Script membuka website dengan
browser tanpa layar (Playwright), login memakai akun Anda, lalu mengambil data
yang dimuat oleh website itu sendiri:

  - Dashboard          → tab "Dashboard"           (ditambah 1 baris tiap jalan = riwayat)
  - Report Kehadiran   → tab "Kehadiran"           (riwayat sejak 1 Des; hari ini & kemarin diperbarui)
  - Daftar FPTK - OS   → tab "FPTK"                (ditimpa, semua halaman)
  - Daftar Karyawan-OS → tab "Karyawan OS"         (ditimpa, semua halaman)
  - status tiap jalan  → tab "Log"

PENTING: repo ini publik, jadi log GitHub Actions bisa dilihat siapa saja.
Script ini TIDAK mencetak data, angka, atau pesan error lengkap ke log —
semua detail hanya dikirim ke Google Sheet.

Variabel lingkungan (GitHub Secrets):
  SICEPAT_USERNAME, SICEPAT_PASSWORD   akun SSO SiCepat
  SHEET_WEBHOOK_URL, SHEET_TOKEN        URL & token Apps Script di Google Sheet
  MASK_PII (opsional, default "true")   samarkan KTP/telepon/tgl lahir/email/alamat/rekening
"""

from __future__ import annotations

import json
import os
import re
import sys
import time
import traceback
from datetime import date, datetime, timedelta
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit
from zoneinfo import ZoneInfo

import requests
from playwright.sync_api import Route, sync_playwright

BASE = "https://hr-external.sicepat.com"
WIB = ZoneInfo("Asia/Jakarta")
PAGE_SIZE = 100
ATTENDANCE_START = date(2026, 12, 1)   # riwayat kehadiran disimpan mulai tanggal ini
MAX_ATT_DAYS_PER_RUN = 10             # batasi agar satu kali jalan tidak terlalu lama
MAX_PAGES = 200

USER = os.environ.get("SICEPAT_USERNAME", "")
PASS = os.environ.get("SICEPAT_PASSWORD", "")
WEBHOOK = os.environ.get("SHEET_WEBHOOK_URL", "")
TOKEN = os.environ.get("SHEET_TOKEN", "")
MASK = os.environ.get("MASK_PII", "true").strip().lower() != "false"


def say(msg: str) -> None:
    """Satu-satunya output ke log publik: pesan status tanpa data."""
    print(f"[{datetime.now(WIB):%H:%M}] {msg}", flush=True)


class LoginFailed(Exception):
    pass


class Ditolak(RuntimeError):
    """Server menolak akses (401/403/429). Tidak dicoba lagi di jalan yang sama."""


def baca_json(resp):
    """Isi JSON sebuah jawaban. Kalau bukan JSON, galatnya memuat kode status supaya penyebabnya terlihat di tab Log."""
    if resp.status in (401, 403, 429):
        raise Ditolak(f"server menolak ({resp.status})")
    try:
        return resp.json()
    except Exception:
        jenis = (resp.headers.get("content-type") or "tanpa jenis").split(";")[0]
        raise RuntimeError(f"server menjawab {resp.status} {jenis}, bukan data") from None


# ---------------------------------------------------------------- data helpers

PII_TOKENS = {
    "ktp", "identity", "idcard", "phone", "telp", "telepon", "mobile", "hp", "handphone",
    "birth", "lahir", "dob", "bod", "pob", "email", "address", "alamat", "npwp", "bank",
    "rekening", "account", "mother", "ibu", "kk", "sim", "attachments", "image", "file",
}
# Data organisasi (bukan data pribadi): jangan disamarkan
NON_PERSONAL_PREFIX = ("branch.", "provider.", "category.", "fptk_category.", "position.",
                       "shift.", "required_date.", "requested_by.")

# Pola data pribadi di dalam teks bebas (catatan, dll.)
RE_KTP = re.compile(r"\b\d{16}\b")
RE_PHONE = re.compile(r"(?<!\d)(?:\+?62|0)8\d{7,11}(?!\d)")
RE_EMAIL = re.compile(r"[\w.+-]+@[\w-]+\.[\w.]+")


def scrub(text: str) -> str:
    """Samarkan nomor KTP, telepon, dan email yang muncul di dalam teks apa pun."""
    if not MASK:
        return text
    text = RE_KTP.sub(lambda m: mask(m.group()), text)
    text = RE_PHONE.sub(lambda m: mask(m.group()), text)
    return RE_EMAIL.sub(lambda m: mask(m.group()), text)


def key_tokens(key: str) -> set[str]:
    key = re.sub(r"([a-z])([A-Z])", r"\1_\2", key)          # camelCase → camel_case
    return {t for t in re.split(r"[^a-zA-Z0-9]+", key.lower()) if t}


def is_pii(key: str) -> bool:
    if key.startswith(NON_PERSONAL_PREFIX) and "attachments" not in key:
        return False
    toks = key_tokens(key)
    if toks & {"date", "has", "expired", "fup"} and "attachments" not in toks:
        return False  # tanggal kedaluwarsa / ya-tidak, bukan data pribadi
    return bool(toks & PII_TOKENS) or "idcard" in key.lower().replace("_", "")


def mask(value) -> str:
    s = "" if value is None else str(value)
    if len(s) <= 4:
        return "*" * len(s)
    return "*" * (len(s) - 4) + s[-4:]


def flatten(obj, prefix: str = "") -> dict:
    out = {}
    if isinstance(obj, dict):
        for k, v in obj.items():
            name = f"{prefix}.{k}" if prefix else str(k)
            if isinstance(v, dict):
                out.update(flatten(v, name))
            elif isinstance(v, list):
                if not v:
                    out[name] = ""
                elif all(isinstance(x, dict) for x in v):
                    # daftar objek (mis. karyawan di dalam FPTK) → hanya jumlahnya, tanpa data pribadi
                    out[name] = len(v)
                else:
                    out[name] = ", ".join(str(x) for x in v)
            else:
                out[name] = v
    return out


def cell(v):
    if v is None:
        return ""
    if isinstance(v, bool):
        return "Ya" if v else "Tidak"
    if isinstance(v, (int, float)):
        return v
    s = scrub(str(v))
    # cegah Sheets mengubah angka panjang (KTP/telepon) jadi notasi ilmiah
    if re.fullmatch(r"0\d+|\d{12,}", s):
        return "'" + s
    return s


def to_table(records: list[dict]) -> tuple[list[str], list[list]]:
    flat = [flatten(r) for r in records]
    headers: list[str] = []
    for r in flat:
        for k in r:
            if k not in headers:
                headers.append(k)
    rows = []
    for r in flat:
        row = []
        for h in headers:
            v = r.get(h)
            row.append(mask(v) if (MASK and v not in (None, "") and is_pii(h)) else cell(v))
        rows.append(row)
    return headers, rows


def find_records(data) -> list[dict]:
    """Cari daftar data (list of dict) terbesar di dalam JSON respons API."""
    best: list = []

    def walk(o):
        nonlocal best
        if isinstance(o, list):
            if o and all(isinstance(x, dict) for x in o) and len(o) > len(best):
                best = o
            for x in o:
                walk(x)
        elif isinstance(o, dict):
            for v in o.values():
                walk(v)

    walk(data)
    return best


def find_total(data) -> int | None:
    names = {"total", "total_data", "totaldata", "total_items", "totalitems", "total_rows",
             "count", "total_count", "totalcount", "total_record", "total_records"}
    found = None

    def walk(o):
        nonlocal found
        if found is not None:
            return
        if isinstance(o, dict):
            for k, v in o.items():
                if k.lower() in names and isinstance(v, int):
                    found = v
                    return
            for v in o.values():
                if isinstance(v, (dict,)):
                    walk(v)

    walk(data)
    return found


def with_params(url: str, **params) -> str:
    parts = urlsplit(url)
    q = dict(parse_qsl(parts.query, keep_blank_values=True))
    q.update({k: str(v) for k, v in params.items()})
    return urlunsplit(parts._replace(query=urlencode(q)))


# ---------------------------------------------------------------- browser steps

def login(page) -> None:
    page.goto(f"{BASE}/dashboard", wait_until="domcontentloaded")
    page.wait_for_timeout(2000)
    pw = page.locator("#password")
    try:
        pw.wait_for(state="visible", timeout=15000)
    except Exception:
        if "/dashboard" in page.url:
            return  # sudah login
        raise LoginFailed("Halaman login tidak muncul")
    # Catat jawaban server saat login: alamat, kode status, dan pesan saja (tanpa token)
    answers: list[str] = []

    def on_resp(resp):
        try:
            if resp.request.method not in ("POST", "PUT") or "sicepat" not in resp.url:
                return
            parts = urlsplit(resp.url)
            msg = ""
            try:
                j = resp.json()
                if isinstance(j, dict):
                    msg = str(j.get("message") or j.get("error") or j.get("msg") or "")[:150]
            except Exception:
                pass
            answers.append(f"{parts.netloc}{parts.path} -> {resp.status} {msg}".strip())
        except Exception:
            pass

    page.on("response", on_resp)
    page.locator("#username").fill(USER)
    pw.fill(PASS)
    page.locator("button[type=submit]").click()
    toasts: list[str] = []

    # Tunggu sampai form login hilang dan kita berada di aplikasi HR
    deadline = time.time() + 60
    while time.time() < deadline:
        page.wait_for_timeout(1000)
        try:
            for t in page.locator(".ant-message, .ant-notification, .ant-alert, [role=alert], "
                                  ".ant-form-item-explain-error").all_inner_texts():
                t = t.strip()[:150]
                if t and t not in toasts:
                    toasts.append(t)
        except Exception:
            pass
        try:
            parts = urlsplit(page.url)
            on_app = parts.netloc == "hr-external.sicepat.com" and not parts.path.startswith("/login")
            pw_visible = page.locator("#password").count() > 0 and page.locator("#password").first.is_visible()
        except Exception:
            continue  # halaman sedang berpindah
        if on_app and not pw_visible:
            page.remove_listener("response", on_resp)
            page.wait_for_timeout(2000)
            return

    # Gagal: catat pesan dari halaman login (hanya ke Sheet, bukan log publik)
    msgs = []
    try:
        msgs = page.locator(
            ".ant-message, .ant-notification, .ant-alert, .ant-form-item-explain-error, [role=alert], .error, .text-danger"
        ).all_inner_texts()
    except Exception:
        pass
    parts = urlsplit(page.url)
    page.remove_listener("response", on_resp)
    seen = toasts + [m.strip()[:150] for m in msgs if m.strip() and m.strip()[:150] not in toasts]
    detail = " / ".join(seen)[:300] or "tidak ada pesan di layar"
    server = " ; ".join(answers[-5:])[:400] or "tidak ada request login terkirim"
    raise LoginFailed(f"Login gagal. Layar: {detail}. Server: {server}. Halaman: {parts.netloc}{parts.path}")


def get_dashboard(page) -> dict:
    result: dict = {}

    def handle(route: Route):
        if route.request.method != "GET" or "data" in result:
            return route.continue_()
        try:
            resp = route.fetch()
            body = baca_json(resp)
            result["data"] = body.get("data", body) if isinstance(body, dict) else body
            route.fulfill(response=resp)
        except Exception as e:
            result["error"] = e
            route.continue_()

    pattern = re.compile(r"/v1/hr-external/dashboard(\?|$)")
    page.route(pattern, handle)
    try:
        page.goto(f"{BASE}/dashboard", wait_until="domcontentloaded")
        deadline = time.time() + 60
        while "data" not in result and "error" not in result and time.time() < deadline:
            page.wait_for_timeout(500)
    finally:
        page.unroute(pattern)
    if "error" in result:
        raise type(result["error"])(str(result["error"])) if isinstance(result["error"], Ditolak) else RuntimeError(str(result["error"])[:300])
    if "data" not in result:
        raise RuntimeError("data dashboard tidak dimuat dalam 60 detik")
    return flatten(result["data"])


def get_paged_list(page, path: str, api_fragment: str) -> list[dict]:
    """
    Buka halaman daftar; saat website meminta data halaman pertama, script ikut
    meminta semua halaman lain memakai permintaan (dan login) yang sama.
    """
    result: dict = {}

    def handle(route: Route):
        req = route.request
        if req.method != "GET" or "records" in result:
            return route.continue_()
        try:
            records: list[dict] = []
            total = None
            size = PAGE_SIZE
            for p in range(1, MAX_PAGES + 1):
                url = with_params(req.url, limit=size, offset=len(records), page=p)
                resp = route.fetch(url=url)
                data = baca_json(resp)
                chunk = find_records(data)
                if total is None:
                    total = find_total(data)
                    # server membatasi jumlah per halaman → ikuti batasnya
                    if total and 0 < len(chunk) < size and total > len(chunk):
                        size = len(chunk)
                records.extend(chunk)
                if not chunk or (total is not None and len(records) >= total):
                    break
                if total is None and len(chunk) < size:
                    break
            result["records"] = records
            result["total"] = total
        except Exception as e:  # dicatat di Sheet, tidak di log publik
            result["error"] = e
        route.continue_()

    pattern = re.compile(re.escape(api_fragment) + r"(\?|$)")
    page.route(pattern, handle)
    try:
        page.goto(f"{BASE}{path}", wait_until="domcontentloaded")
        deadline = time.time() + 120
        while "records" not in result and "error" not in result and time.time() < deadline:
            page.wait_for_timeout(500)
    finally:
        page.unroute(pattern)

    if "error" in result:
        raise (Ditolak if isinstance(result["error"], Ditolak) else RuntimeError)(f"{path}: {str(result['error'])[:300]}")
    if "records" not in result:
        raise RuntimeError(f"{path}: data tidak dimuat dalam 2 menit")
    recs = result["records"]
    if result.get("total") and len(recs) < result["total"]:
        raise RuntimeError(f"{path}: hanya {len(recs)} dari {result['total']} baris terambil")
    return recs


def get_attendance(page, days: list[date]) -> tuple[list[str], list[list]]:
    """
    Report Kehadiran memakai dashboard Metabase; ambil hasil query kartunya per tanggal
    (Metabase membatasi 2.000 baris per query, jadi satu tanggal per query).
    """
    cards: list[dict] = []
    tolak: list[int] = []

    def on_response(resp):
        u = resp.url
        if "metabase" in u and "/embed/" in u and resp.status in (401, 403, 429):
            tolak.append(resp.status)
        if "metabase" in u and "/api/embed/" in u and "/card/" in u:
            try:
                j = resp.json()
                d = j.get("data") or {}
                if "rows" in d and "cols" in d:
                    cards.append(d)
            except Exception:
                pass

    headers: list[str] = []
    all_rows: list[list] = []
    page.context.on("response", on_response)
    try:
        page.goto(f"{BASE}/report-attendance", wait_until="domcontentloaded")
        page.wait_for_load_state("networkidle", timeout=30000)
        rng = page.locator(".ant-picker-range").first
        rng.wait_for(state="visible", timeout=30000)
        for day in days:
            cards.clear()
            ds = day.strftime("%Y-%m-%d")
            want = day.strftime("%d-%m-%Y")
            start = rng.locator("input").nth(0)
            end = rng.locator("input").nth(1)
            start.click(); start.fill(ds); start.press("Enter")
            end.click(); end.fill(ds); end.press("Enter")
            page.keyboard.press("Escape")
            page.get_by_role("button", name=re.compile("Tampilkan", re.I)).first.click()

            deadline = time.time() + 90
            match = None
            while time.time() < deadline and match is None:
                page.wait_for_timeout(1000)
                if tolak:   # tidak ada gunanya menunggu 90 detik
                    raise Ditolak(f"report-attendance: server laporan SiCepat (Metabase) menolak ({tolak[0]})")
                for d in cards:
                    names = [c.get("display_name") or c.get("name") or "" for c in d.get("cols", [])]
                    if not any(n.upper() == "KETERANGAN" for n in names):
                        continue
                    rows = d.get("rows", [])
                    if not rows or str(rows[0][0]) == want:
                        match = d
                        break
            if match is None:
                raise RuntimeError(f"report-attendance: data {want} tidak dimuat")
            cols = match["cols"]
            hdr = [c.get("display_name") or c.get("name") or f"kolom{i+1}" for i, c in enumerate(cols)]
            names = [c.get("name") or h for c, h in zip(cols, hdr)]
            if not headers:
                headers = hdr
            for r in match["rows"]:
                all_rows.append([
                    mask(v) if (MASK and v not in (None, "") and is_pii(n)) else cell(v)
                    for v, n in zip(r, names)
                ])
    finally:
        page.context.remove_listener("response", on_response)
    return headers, all_rows


def attendance_days_to_fetch() -> list[date]:
    """Tanggal yang belum ada di tab Kehadiran, ditambah hari ini & kemarin (data masih bisa berubah)."""
    today = datetime.now(WIB).date()
    have: set[str] = set()
    known = False
    try:
        r = requests.get(WEBHOOK, params={"token": TOKEN, "action": "attDates"}, timeout=60).json()
        if isinstance(r.get("dates"), list):
            have = set(r["dates"])
            known = True
    except Exception:
        pass
    if not known:            # Apps Script versi lama: ambil hari ini saja
        return [today]
    days, d = [], ATTENDANCE_START
    while d <= today:
        if d.strftime("%d-%m-%Y") not in have or d >= today - timedelta(days=1):
            days.append(d)
        d += timedelta(days=1)
    # yang terbaru dulu, dibatasi per jalan; sisanya diambil pada jalan berikutnya
    return sorted(days, reverse=True)[:MAX_ATT_DAYS_PER_RUN]


# ---------------------------------------------------------------- Sheet

def sheet_paused() -> bool:
    r = requests.get(WEBHOOK, params={"token": TOKEN}, timeout=60)
    j = r.json()
    if not j.get("ok"):
        raise RuntimeError("Apps Script menolak (token salah?)")
    return bool(j.get("paused"))


def send(payload: dict) -> None:
    payload["token"] = TOKEN
    r = requests.post(WEBHOOK, data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
                      headers={"Content-Type": "application/json"}, timeout=180)
    j = r.json()
    if not j.get("ok"):
        raise RuntimeError("Apps Script menolak data")


# ---------------------------------------------------------------- main

JEDA_ULANG = (20, 60)       # detik menunggu sebelum putaran kedua dan ketiga
BATAS_MULAI_ULANG = 400     # detik sejak mulai; sesudah ini tidak mengulang lagi (batas GitHub 12 menit)


def jalankan(steps, simpan, tunggu, detik) -> dict[str, Exception]:
    """
    Menjalankan semua langkah, lalu mengulang yang gagal. SSO kadang menjawab kosong beberapa saat.
    simpan(nama, hasil) dipanggil sekali per langkah yang berhasil. Mengembalikan langkah yang tetap gagal.
    """
    gagal: dict[str, Exception] = {}
    for putaran in range(len(JEDA_ULANG) + 1):
        sisa = [(n, f) for n, f in steps if putaran == 0 or n in gagal and not isinstance(gagal[n], Ditolak)]
        if putaran and (not sisa or detik() + JEDA_ULANG[putaran - 1] > BATAS_MULAI_ULANG):
            break
        if putaran:
            say(f"Mencoba lagi: {', '.join(n for n, _ in sisa)}")
            tunggu(JEDA_ULANG[putaran - 1])
        for n, f in sisa:
            if putaran and detik() > BATAS_MULAI_ULANG:
                break
            try:
                simpan(n, f())
                gagal.pop(n, None)
                say(f"{n}: selesai")
            except Exception as e:
                gagal[n] = e
                say(f"{n}: gagal (detail di tab Log)")
    return gagal


def main() -> int:
    missing = [n for n, v in [("SICEPAT_USERNAME", USER), ("SICEPAT_PASSWORD", PASS),
                              ("SHEET_WEBHOOK_URL", WEBHOOK), ("SHEET_TOKEN", TOKEN)] if not v]
    if missing:
        say("Secret belum diisi: " + ", ".join(missing) + " - dilewati.")
        return 0  # belum disetup: jangan dianggap gagal (hindari email error tiap 15 menit)

    try:
        if sheet_paused():
            say("Dijeda (Pengaturan!B1 = JEDA). Tidak ada yang dijalankan.")
            return 0
    except Exception:
        say("Tidak bisa menghubungi Google Sheet. Periksa SHEET_WEBHOOK_URL / SHEET_TOKEN.")
        return 1

    started = datetime.now(WIB)
    stamp = started.strftime("%Y-%m-%d %H:%M")
    tables: list[dict] = []
    log = {"waktu": stamp, "status": "OK", "detail": []}
    login_failed = False

    att_days = attendance_days_to_fetch()

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        ctx = browser.new_context(locale="id-ID", timezone_id="Asia/Jakarta",
                                  viewport={"width": 1366, "height": 900})
        page = ctx.new_page()
        page.set_default_timeout(45000)
        try:
            login(page)

            steps = [
                ("Dashboard", lambda: get_dashboard(page)),
                ("FPTK", lambda: get_paged_list(page, "/fptk/list", "/employee-fulfillment/fptk")),
                ("Karyawan OS", lambda: get_paged_list(page, "/input-employee/list", "/employee-fulfillment/employees")),
                ("Kehadiran", lambda: get_attendance(page, att_days)),
            ]

            def simpan(name, res):
                if name == "Dashboard":
                    headers = ["Waktu (WIB)"] + list(res.keys())
                    tables.append({"sheet": "Dashboard", "mode": "append",
                                   "headers": headers, "rows": [[stamp] + [cell(v) for v in res.values()]]})
                    log["detail"].append("Dashboard: 1")
                elif name == "Kehadiran":
                    headers, rows = res
                    tables.append({"sheet": "Kehadiran", "mode": "upsert", "key": "TANGGAL",
                                   "keys": [d.strftime("%d-%m-%Y") for d in att_days],
                                   "headers": headers, "rows": rows})
                    log["detail"].append(f"Kehadiran: {len(att_days)} hari, {len(rows)} baris")
                else:
                    if name == "FPTK":
                        for f in res:   # kuota sebenarnya = jumlah man_power semua posisi
                            pos = f.get("positions") or []
                            f["quota"] = sum(int(p.get("man_power") or 0) for p in pos if isinstance(p, dict)) \
                                or f.get("required_man_power") or 0
                            f["positions_names"] = ", ".join(str(p.get("name", "")) for p in pos if isinstance(p, dict))
                    headers, rows = to_table(res)
                    tables.append({"sheet": name, "mode": "replace", "headers": headers, "rows": rows})
                    log["detail"].append(f"{name}: {len(rows)}")

            gagal = jalankan(steps, simpan, lambda d: page.wait_for_timeout(d * 1000),
                             lambda: (datetime.now(WIB) - started).total_seconds())
            for name, e in gagal.items():
                log["status"] = "SEBAGIAN"
                log["detail"].append(f"{name}: GAGAL - {repr(e)[:300]}")
        except LoginFailed as e:
            login_failed = True
            log["status"] = "LOGIN GAGAL"
            log["detail"].append(str(e))
            say("Login gagal (detail di tab Log)")
        except Exception as e:
            log["status"] = "ERROR"
            log["detail"].append(repr(e)[:500] + " | " + traceback.format_exc(limit=2)[-500:])
            say("Error (detail di tab Log)")
        finally:
            browser.close()

    dur = (datetime.now(WIB) - started).seconds
    tables.append({"sheet": "Log", "mode": "append",
                   "headers": ["Waktu (WIB)", "Status", "Durasi (detik)", "Detail"],
                   "rows": [[stamp, log["status"], dur, " | ".join(log["detail"])]]})
    try:
        send({"tables": tables, "login_failed": login_failed, "success": not login_failed})
        say("Terkirim ke Google Sheet")
    except Exception:
        say("Gagal mengirim ke Google Sheet")
        return 1

    return 0 if log["status"] == "OK" else 1


if __name__ == "__main__":
    sys.exit(main())
