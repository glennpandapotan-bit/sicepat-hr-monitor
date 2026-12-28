"""Sementara: mencatat bentuk jawaban laporan kehadiran ke tab "Diagnosa". Tanpa token dan tanpa data orang."""
import re, time, json
from datetime import timedelta
from sicepat_sync import *

out = []
t0 = time.time()
def note(*a): out.append([f"{time.time()-t0:.0f}", " ".join(str(x) for x in a)[:3000]])
def aman(u):
    p = urlsplit(u)
    q = re.sub(r"[\w-]{25,}(\.[\w-]+)*", "<token>", p.query)
    return p.netloc + re.sub(r"[\w-]{25,}(\.[\w-]+)*", "<token>", p.path) + ("?" + q[:200] if q else "")

def lihat(r):
    try:
        u = r.url
        if "metabase" in u and "/api/" in u:
            s = ""
            try:
                j = r.json()
                if isinstance(j, dict):
                    d = j.get("data") if isinstance(j.get("data"), dict) else {}
                    s = f"status={j.get('status')} error={str(j.get('error'))[:300]} kunci={list(j)[:12]}"
                    if "rows" in d:
                        i = [c.get("display_name") for c in d.get("cols", [])]
                        s += f" baris={len(d['rows'])} kolom={i} tgl={[str(x[0])[:25] for x in d['rows'][:1] + d['rows'][-1:]] if i and 'TANGGAL' in str(i[0]).upper() else '-'}"
            except Exception as e:
                s = "bukan JSON " + type(e).__name__
            note(r.status, r.request.method, aman(u), s)
        elif "sicepat" in u and "report" in u or r.status >= 400:
            note(r.status, r.request.method, aman(u), r.headers.get("content-type"))
    except Exception as e:
        note("err", type(e).__name__)

with sync_playwright() as p:
    b = p.chromium.launch(headless=True)
    c = b.new_context(locale="id-ID", timezone_id="Asia/Jakarta", viewport={"width": 1366, "height": 900})
    page = c.new_page(); page.set_default_timeout(45000)
    try:
        login(page); note("login ok")
        c.on("response", lihat)
        c.on("requestfailed", lambda r: note("GAGAL", aman(r.url), r.failure))
        page.goto(f"{BASE}/report-attendance", wait_until="domcontentloaded")
        page.wait_for_load_state("networkidle", timeout=30000)
        rng = page.locator(".ant-picker-range").first; rng.wait_for(state="visible", timeout=30000)
        note("input awal", [x.input_value() for x in rng.locator("input").all()], "tombol", page.get_by_role("button").all_inner_texts()[:15])
        today = datetime.now(WIB).date()
        for n in (0, 1, 5):
            ds = (today - timedelta(days=n)).strftime("%Y-%m-%d")
            note("=== minta", ds)
            s, e = rng.locator("input").nth(0), rng.locator("input").nth(1)
            s.click(); s.fill(ds); s.press("Enter"); e.click(); e.fill(ds); e.press("Enter")
            page.keyboard.press("Escape")
            note("input terisi", [x.input_value() for x in rng.locator("input").all()])
            page.get_by_role("button", name=re.compile("Tampilkan", re.I)).first.click()
            page.wait_for_timeout(45000)
            for f in page.frames:
                if "metabase" in f.url:
                    t = f.locator("body").inner_text(timeout=5000)
                    note("frame", aman(f.url), "panjang teks", len(t), "pesan", re.findall(r"(?i)[^\n]*(?:error|wrong|problem|no results|too long|timeout|tidak ada)[^\n]*", t)[:5])
        note("url", aman(page.url))
    except Exception as e:
        note("ERR", type(e).__name__, re.sub(r"[\w-]{40,}", "<token>", str(e))[:400])
    finally:
        b.close()
send({"tables": [{"sheet": "Diagnosa", "mode": "replace", "headers": ["detik", "catatan"], "rows": out}]})
say("Diagnosa terkirim")
