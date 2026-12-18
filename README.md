# AnuarJohari_TestLAB — App Android

App Android untuk portal **AnuarJohari_TestLAB**: platform pengujian HTML, PHP, Python, MySQL dan PostgreSQL sebelum kod dinaikkan ke server production.

## Muat turun APK
APK dibina automatik oleh GitHub Actions setiap kali kod ditolak ke cawangan `testlab-app`.
Ambil `TestLAB.apk` terkini di halaman **Releases** (tag `testlab-build-N`).

## Ciri
- Membuka portal TestLAB (lalai: `https://testlab.kami4u.link`). Alamat boleh ditukar: menu ⋮ › **Tetapan portal**.
- Sesi log masuk diingati antara pembukaan app.
- **Muat naik fail** dari telefon ke workspace ujian (butang Muat naik di portal).
- **Muat turun** fail dan laporan ujian ke folder *Downloads* telefon.
- **Pratonton Web** dibuka dalam tetingkap dalam app; log masuk pelayan pratonton boleh diingati.
- Pautan luar (Google Drive dan lain-lain) dibuka dalam pelayar telefon.
- **Kemas kini automatik**: app menyemak release `testlab-build-N` terkini dan menawarkan untuk memasangnya.
- **✦ Maya** di bar atas membuka panel Maya (Claude) berbingkai kuning di ruang bawah senarai fail portal (pada telefon: separuh bawah skrin). **Ketik dua kali pada tab Maya** (atau ⤢) untuk skrin penuh, ketik dua kali sekali lagi untuk kembali. Maya membaca fail yang dibuka dan output ujian terakhir, dan menyimpan pembetulan ke portal. Berfungsi dengan portal lama dan baharu.
- **Tetapan Box** (menu ⋮): pautan kongsi Box, kata laluan dan storan utama (Box / Google Drive). Disimpan di portal, jadi sama seperti dalam Tetapan portal. Menu ⋮ › Segerak storan (Box) memuat turun fail terkini.
- Menu ⋮: Muat semula, Laman utama, Buka dalam pelayar, Log keluar & kosongkan sesi, Semak kemas kini.

## Pemasangan
1. Buka halaman Releases di telefon dan muat turun `TestLAB.apk`.
2. Benarkan pemasangan daripada sumber tidak diketahui jika diminta.
3. Buka **TestLAB** dan log masuk dengan nama pengguna & kata laluan portal.

Keperluan: Android 8.0 (API 26) ke atas.

## Tandatangan
APK ditandatangani dengan kunci tetap daripada GitHub Secrets (`LEGALS_KEYSTORE_B64`, `LEGALS_KS_PASS`).
Jika secret tiada, APK ditandatangani dengan kunci sementara dan kemas kini perlu dipasang semula (nyahpasang versi lama dahulu).
