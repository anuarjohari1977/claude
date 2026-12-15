#!/usr/bin/env python3
"""Sediakan dashboard HTML untuk dibungkus dalam app Android.

Guna:  python3 tools/prepare_web.py [dashboard/sla-isd-zon3-zon5.html]

Apa yang dibuat (kandungan & data dashboard TIDAK diubah):
  1. Sisip <script src="android-shim.js"> sebagai skrip pertama dalam <head>
     (jambatan simpan fail ke folder Download, tetapan Apps Script, butang Tetapan App).
  2. scriptUrl / scriptKey dalam DRIVE dan PDF_DRIVE dibaca daripada tetapan app.
  3. Pautan CDN (d3, jsPDF, autotable, pdf.js, ExcelJS) ditukar ke salinan tempatan
     dalam assets/web/lib supaya laporan PDF/XLSX boleh dijana tanpa internet.
Hasil: app/src/main/assets/web/index.html
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "dashboard" / "sla-isd-zon3-zon5.html"
OUT = ROOT / "app" / "src" / "main" / "assets" / "web" / "index.html"
LIB = ROOT / "app" / "src" / "main" / "assets" / "web" / "lib"

CDN = {
    "https://cdnjs.cloudflare.com/ajax/libs/d3/7.8.5/d3.min.js": "lib/d3.min.js",
    "https://cdnjs.cloudflare.com/ajax/libs/jspdf/2.5.1/jspdf.umd.min.js": "lib/jspdf.umd.min.js",
    "https://cdnjs.cloudflare.com/ajax/libs/jspdf-autotable/3.8.2/jspdf.plugin.autotable.min.js": "lib/jspdf.plugin.autotable.min.js",
    "https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.min.js": "lib/pdf.min.js",
    "https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.worker.min.js": "lib/pdf.worker.min.js",
    "https://cdn.jsdelivr.net/npm/exceljs@4.4.0/dist/exceljs.min.js": "lib/exceljs.min.js",
    "https://cdnjs.cloudflare.com/ajax/libs/exceljs/4.4.0/exceljs.min.js": "lib/exceljs.min.js",
}


def main() -> None:
    html = SRC.read_text(encoding="utf-8")
    if "android-shim.js" in html:
        sys.exit("Fail ini sudah disediakan untuk Android; guna fail HTML asal daripada web.")

    # 1. shim mesti dimuat sebelum skrip dashboard
    html, n = re.subn(r"(<head[^>]*>)", r'\1\n<script src="android-shim.js"></script>', html, count=1, flags=re.I)
    if n != 1:
        sys.exit("Tag <head> tidak ditemui.")

    # 2. tetapan Apps Script daripada app (hanya nilai kosong '' diganti; nilai yang sudah diisi dikekalkan)
    cfg_re = re.compile(r"\b(scriptUrl|scriptKey):\s*''")
    html, n = cfg_re.subn(lambda m: f"{m.group(1)}: ((window.__APP_CFG || {{}}).{m.group(1)} || '')", html)
    print(f"  tetapan scriptUrl/scriptKey disambung: {n}")

    # 3. pustaka tempatan
    for url, local in CDN.items():
        if url in html:
            if not (LIB / pathlib.Path(local).name).exists():
                sys.exit(f"Pustaka tempatan tiada: {local}")
            html = html.replace(url, local)
            print(f"  {local}")
    left = sorted(set(re.findall(r"https://(?:cdnjs\.cloudflare\.com|cdn\.jsdelivr\.net|unpkg\.com)/[^\"' )]+", html)))
    if left:
        print("  AMARAN: pautan CDN belum ditukar (perlukan internet):", *left, sep="\n    ")

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(html, encoding="utf-8")
    snap = re.search(r'id="snapshot">\{"at":"([^"]*)"', html)
    print(f"OK -> {OUT.relative_to(ROOT)} ({OUT.stat().st_size / 1e6:.1f} MB, salinan data: {snap.group(1) if snap else 'tiada'})")


if __name__ == "__main__":
    main()
