# ANUAR DOCFIX — Apps Pembaikan Dokumen & Gambar (Claude AI)

Android (Kotlin + Jetpack Compose), tema futuristic neon/HUD.
Disediakan oleh: KHAIRUL ANUAR JOHARI

## Modul
**01 · Pembaikan Dokumen ikut Komen** — PDF, Word (.docx), Slides (.pptx), Diagram (PNG/JPG, .drawio, .svg, .mmd), TXT
- **Skrin 1 – Dokumen dibaiki**: dokumen sasaran (cth. CADANGAN_DRP.docx). Blok yang terlibat ditanda; tekan blok untuk edit manual
- **Skrin 2 – Dokumen komen**: dokumen rujukan (cth. borang DRCF / Document Review Comment Form). Tab KOMEN papar dokumen komen; tab PEMBETULAN senaraikan pembetulan bagi setiap komen
- **BAIKI IKUT KOMEN**: Claude membaca setiap komen di Skrin 2, kemudian menjana pembetulan pada Skrin 1 (ASAL → BAHARU), termasuk menambah perenggan baharu (akronim, glosari, nota, prosedur). Setiap item ada status DONE / PARTIALLY UPDATED / NO CHANGES + tindakan
- TERIMA / TOLAK setiap pembetulan → simpan dokumen diperbaiki + **laporan maklum balas** (status & tindakan bagi setiap nombor komen, sedia disalin ke borang komen)
- Telefon: skrin atas-bawah (pemisah boleh diseret). Tablet/landskap: sebelah-menyebelah
- Butang semakan:
  - ⚡ **PANTAS** – offline: ruang berganda, perkataan berulang, tanda baca, ejaan lazim BM/English
  - **SEMAK AYAT** – pemeriksaan ayat (struktur, tatabahasa, tanda baca, kejelasan)
  - **AYAT + PERKATAAN** – pemeriksaan ayat & perkataan (ejaan, imbuhan, istilah, konsistensi)
  - **SEMAKAN PENUH** – editor AI menyeluruh (struktur, format, fakta bercanggah)
  - **MERMAID** (diagram) – Claude lukis semula diagram yang telah diperbaiki
- Simpan: DOCX/PPTX dikemas kini terus dalam XML asal (format, gambar, jadual kekal); PDF dijana semula sebagai PDF teks; laporan komen (.txt)
- PDF imbasan (tiada teks) → Claude baca (OCR) dahulu secara automatik

**02 · Pembaikan Gambar**
- **BUANG**: lorek dengan jari → BUANG KAWASAN (OpenCV inpainting); atau taip "orang / tulisan / logo" → Claude cari & tanda kawasan
- **EDIT**: putar, flip, kelabu, tajam, imbas dokumen (hitam-putih), cerah/kontras/warna dengan pratonton langsung, undo
- **OCR**: OCR PANTAS (ML Kit, offline) atau OCR AI (Claude, lebih tepat) → salin, kongsi, atau hantar terus ke semakan dokumen

Boleh juga **Share** fail/gambar dari WhatsApp/Files/Gmail terus ke apps.

## Library dokumen & lain-lain yang digunakan
| Fungsi | Library |
|---|---|
| UI futuristic | Jetpack Compose + Material 3 (BOM 2024.12.01), material-icons-extended |
| Claude API | OkHttp 4.12 + org.json (Messages API, model boleh ditukar) |
| Baca teks PDF | `com.tom-roush:pdfbox-android:2.0.27.0` |
| Pratonton & jana PDF | `android.graphics.pdf.PdfRenderer` / `PdfDocument` (terbina dalam Android) |
| Word & Slides | Pembaca/penulis OOXML sendiri (`doc/Ooxml.kt`) — ringan, tanpa Apache POI |
| Buang objek / tajam / imbas | `org.opencv:opencv:4.10.0` |
| OCR offline | `com.google.mlkit:text-recognition:16.0.1` |
| Pratonton Mermaid | WebView + mermaid.js (CDN) |

## Cara bina APK
**A. GitHub (automatik):** push folder ini ke repo GitHub → tab *Actions* → workflow **Build APK** berjalan → muat turun artifact **AnuarDocFix-APK**.

**B. Android Studio:** File › Open › pilih folder `AnuarDocFix` → tunggu Gradle sync → Build › Build APK(s).

Keperluan: JDK 17, Android SDK 35, minSdk 26 (Android 8.0+). APK untuk telefon ARM (arm64-v8a, armeabi-v7a).

## Tetapan pertama kali
Buka **TETAPAN** → tampal Claude API key (dari console.anthropic.com › API Keys) → SIMPAN → UJI.
Model lalai: `claude-sonnet-5-5` (boleh tukar ke opus/haiku).

## Struktur kod
```
app/src/main/java/com/anuar/docfix/
├─ MainActivity.kt, DocFixApp.kt, Handoff.kt
├─ ai/Prompts.kt            ← arahan semakan untuk Claude
├─ data/ClaudeClient.kt     ← panggilan API
├─ data/Prefs.kt            ← API key, model, bahasa
├─ doc/                     ← DocLoader, DocExporter, Ooxml, QuickCheck
├─ image/                   ← ImageTools (OpenCV), OcrEngine (ML Kit)
└─ ui/                      ← Home, Settings, doc/ (dwi-skrin), image/, components/ (HUD neon)
```
