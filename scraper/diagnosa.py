"""Sementara: membaca isi pesan penolakan laporan kehadiran ke tab "Diagnosa"."""
import re
from sicepat_sync import *
out = []
def lihat(r):
    if "metabase" in r.url and r.status >= 400 and len(out) < 6:
        h = r.headers
        try: t = re.sub(r"\s+", " ", re.sub(r"<(script|style).*?</\1>|<[^>]+>", " ", r.text(), flags=re.S))[:500]
        except Exception as e: t = type(e).__name__
        out.append([str(r.status), "isi: " + re.sub(r"[\w-]{40,}", "<token>", t) + " | " + str({k: h[k][:80] for k in ("server", "via", "cf-ray", "cf-mitigated", "x-cache", "content-type") if k in h})])
with sync_playwright() as p:
    b = p.chromium.launch(headless=True)
    page = b.new_context(locale="id-ID", timezone_id="Asia/Jakarta").new_page(); page.set_default_timeout(45000)
    try:
        login(page); page.on("response", lihat)
        page.goto(f"{BASE}/report-attendance", wait_until="domcontentloaded")
        rng = page.locator(".ant-picker-range").first; rng.wait_for(state="visible", timeout=30000)
        ds = datetime.now(WIB).strftime("%Y-%m-%d")
        for i in (0, 1):
            x = rng.locator("input").nth(i); x.click(); x.fill(ds); x.press("Enter")
        page.keyboard.press("Escape")
        page.get_by_role("button", name=re.compile("Tampilkan", re.I)).first.click(); page.wait_for_timeout(12000)
    finally: b.close()
send({"tables": [{"sheet": "Diagnosa", "mode": "replace", "headers": ["status", "catatan"], "rows": out or [["-", "tidak ada penolakan"]]}]})
