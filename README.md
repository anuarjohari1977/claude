# SLA ISD Zon 3 & Zon 5 — App Android

App Android (Java, WebView) untuk dashboard **SLA ISD Zon 3 & Zon 5** (kontrak CT220000000036732).
Dashboard HTML yang sama dengan versi web dibungkus dalam app. Data dan kandungan Masterlist tidak diubah.

## Ciri app
- Dashboard SLA, Analisa & Statistik, Search ISD, Top 10 dan semua popup tiket berfungsi seperti versi web. Tema gelap kekal.
- **Data Masterlist terkini dan dokumen PDF** dimuatkan melalui Web App Google Apps Script (`isd-dokumen-apps-script.gs`), sama seperti di laman web. Isi URL dan kunci skrip melalui butang **Tetapan App** dalam bar data. Jika tiada sambungan, app memaparkan salinan data terbenam.
- **Cetak Laporan** (PDF keseluruhan, SLA, Analisa, Summary Cases, XLSX 50K) disimpan ke folder **Download/SLA-ISD** telefon, dan boleh dibuka terus.
- **Muat naik PDF** ke Data Storage dan pemilih fail .xlsx menggunakan pemilih fail Android.
- Pustaka laporan (d3, jsPDF, pdf.js, ExcelJS) dibungkus dalam app, jadi laporan boleh dijana tanpa internet.
- Butang **Kembali** menutup popup terlebih dahulu. Tekan dua kali di skrin utama untuk keluar.
- Tiada pautan terus ke Google Drive dalam app.
- Keperluan: Android 10 ke atas.

## Struktur projek
```
dashboard/sla-isd-zon3-zon5.html   <- fail HTML dashboard asal (versi web)
tools/prepare_web.py               <- sediakan HTML untuk app (tidak ubah data)
app/src/main/assets/web/           <- index.html (hasil prepare), android-shim.js, lib/*.js
app/src/main/java/.../MainActivity.java
app/src/main/res/values/config.xml <- URL & kunci Apps Script lalai (pilihan)
.github/workflows/build-apk.yml    <- bina APK secara automatik di GitHub
```

## Cara 1: Bina APK melalui GitHub (tanpa Android Studio)
1. Cipta repositori **private** di GitHub, kemudian muat naik semua fail dalam folder ini.
2. Buka tab **Actions** dan tunggu "Bina APK" selesai (kira-kira 5 minit). Anda juga boleh tekan **Run workflow**.
3. Muat turun artifact **SLA-ISD-apk**. Di dalamnya ada fail `SLA-ISD.apk`.
4. Pindahkan APK ke telefon dan pasang. Benarkan "Install unknown apps" jika diminta.

Supaya kemas kini APK boleh dipasang terus di atas versi lama, tambah keystore tetap dalam
**Settings › Secrets and variables › Actions**:
`SLA_KEYSTORE_BASE64` (fail .jks dalam base64), `SLA_KEYSTORE_PASSWORD`, `SLA_KEY_ALIAS` dan `SLA_KEY_PASSWORD`.
Jika keystore tidak ditetapkan, APK ditandatangani dengan kunci debug sementara. Dalam keadaan itu, versi lama perlu dinyahpasang sebelum versi baru dipasang.

Untuk mencipta keystore (sekali sahaja):
```
keytool -genkeypair -v -keystore sla-isd.jks -alias slaisd -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 sla-isd.jks > sla-isd.jks.b64
```

## Cara 2: Android Studio
1. Buka Android Studio, pilih **Open**, kemudian pilih folder ini. Tunggu Gradle sync selesai.
2. Jalankan `python3 tools/prepare_web.py` sekali. Fail `index.html` yang sedia ada sudah disediakan.
3. Pilih **Build › Build App Bundle(s) / APK(s) › Build APK(s)**, atau tekan Run untuk pasang terus ke telefon melalui USB.

## Kemas kini dashboard
Apabila dashboard web dikemas kini:
1. Gantikan `dashboard/sla-isd-zon3-zon5.html` dengan fail HTML terbaru (fail asal versi web).
2. Naikkan `versionCode` dan `versionName` dalam `app/build.gradle`.
3. Push ke GitHub. Workflow akan menjalankan `prepare_web.py` dan membina APK baru secara automatik.

## Sambungan Google Drive
- Isi dalam app: **Tetapan App** › URL Web App (`https://script.google.com/macros/s/…/exec`) dan Kunci (nilai `KUNCI` dalam skrip).
- Atau tetapkan nilai lalai dalam `app/src/main/res/values/config.xml` sebelum membina APK.
- Log masuk Google (OAuth / clientId) tidak berfungsi dalam WebView. Gunakan laluan Apps Script.
