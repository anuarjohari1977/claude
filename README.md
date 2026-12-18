# ANUAR INKDOC

Prepared by: KHAIRUL ANUAR JOHARI

Ini app Android yang menukar tulisan tangan dan lakaran kepada dokumen digital.

## Fungsi

| Mod | Apa yang berlaku |
|---|---|
| ✨ **Auto** | Tulisan tangan ditukar kepada **teks digital** sebaik sahaja anda berhenti menulis. Lakaran besar seperti garisan, kotak dan bulatan **dikemaskan secara automatik**. |
| ✍ **Tulis→Teks** | Semua coretan dibaca sebagai tulisan dan ditukar kepada teks. |
| ◻ **Bentuk** | Lukis garisan, kotak atau bulatan, dan ia terus dikemaskan (garisan lurus, segi empat tepat, bulatan atau elips). |
| ✏ **Bebas** | Lukisan kekal seperti yang dilukis. Sesuai untuk tandatangan. |
| ☝ **Pilih/Alih** | Ketik untuk pilih dan seret untuk alih. Seret bulatan di bucu untuk ubah saiz. Ketik teks yang sudah dipilih untuk **betulkan perkataan**. |
| ⌫ **Pemadam** | Sapu objek untuk memadamnya. |
| T **Taip** | Ketik di mana-mana untuk menaip teks. |

- **🖼 Gambar / 📋 Tampal**: masukkan gambar dari galeri atau papan klip, kemudian tulis atau lukis di atasnya. Anda juga boleh "Share" gambar dari app lain terus ke INKDOC.
- **Aa Tukar teks**: tukar semua dakwat di halaman ini kepada teks sekali gus.
- **◇ Kemas bentuk**: kemaskan semua lakaran bebas yang dikenali sebagai bentuk.
- **Zum dan alih halaman**: guna dua jari (cubit untuk zum, seret untuk alih).
- **Berbilang halaman**: guna ◀ ▶ untuk tukar halaman. Menu ☰ ada pilihan halaman baru, padam halaman dan dokumen baru.
- **Bahasa tulisan**: pilih English atau Bahasa Melayu di menu ☰.
- **↶ ↷**: undur dan ulang semula. Penukaran tulisan kepada teks juga boleh diundur, dan dakwat asal akan kembali.
- Dokumen **disimpan automatik** apabila app ditutup.

## Simpan (⇪ Simpan)

| Format | Hasil |
|---|---|
| 📕 PDF | Salinan tepat setiap halaman dalam saiz A4 |
| 📘 Word (.docx) | Teks **boleh diedit**. Lukisan dan gambar menjadi gambar, disusun mengikut kedudukan. |
| 🟦 Google Docs | Fail dibuka dalam app Google Docs. Kemudian ketik ⋮ → **Simpan sebagai Google Docs**. |
| 🔷 draw.io | Setiap kotak, bulatan, garisan dan teks menjadi objek draw.io yang **boleh diedit**. Buka fail di app.diagrams.net. |
| 📤 Kongsi PDF | Hantar terus ke WhatsApp, e-mel, Drive dan sebagainya. |

## Bina APK melalui GitHub (repo anuarjohari1977/claude, branch `inkdoc-app`)

1. Cipta repo baharu di akaun GitHub **anuarjohari1977**, contohnya `anuar-inkdoc`.
2. Muat naik **semua** kandungan folder ini, termasuk folder `.github`.
3. GitHub Actions akan membina APK secara automatik dalam masa lebih kurang 5 minit. Anda boleh semak kemajuannya di tab **Actions**.
4. Muat turun APK dari tab **Releases**. Fail bernama `ANUAR-INKDOC.apk` boleh dimuat turun terus dari telefon.

Kali pertama app dibuka, ia perlu **internet** untuk memuat turun model tulisan tangan (lebih kurang 20 MB). Selepas itu, penukaran tulisan kepada teks berfungsi **tanpa internet**.

## Teknikal
- Kotlin, minSdk 26 (Android 8.0 ke atas)
- Google ML Kit Digital Ink Recognition untuk tulisan tangan (pemprosesan dalam peranti)
- Algoritma geometri sendiri untuk mengemaskan bentuk
- PDF menggunakan `PdfDocument`; DOCX dan draw.io dijana sendiri, tanpa library tambahan
