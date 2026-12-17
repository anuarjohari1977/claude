# AnuarJohari_TestLAB — App Android

App Android untuk portal **AnuarJohari_TestLAB**: platform pengujian HTML, PHP, Python, MySQL dan PostgreSQL sebelum kod dinaikkan ke server production.

## Muat turun APK
APK dibina automatik oleh GitHub Actions setiap kali kod ditolak ke cawangan `testlab-app`.
Ambil `TestLAB.apk` terkini di halaman **Releases** (tag `testlab-build-N`).

## Ciri
- Membuka portal TestLAB (lalai: `https://testlab.kamk4u.link`). Alamat boleh ditukar: menu ⋮ › **Tetapan portal**.
- Sesi log masuk diingati antara pembukaan app.
- **Muat naik fail** dari telefon ke workspace ujian (butang Muat naik di portal).
- **Muat turun** fail dan laporan ujian ke folder *Downloads* telefon.
- **Pratonton Web** dibuka dalam tetingkap dalam app; log masuk pelayan pratonton boleh diingati.
- Pautan luar (Google Drive dan lain-lain) dibuka dalam pelayar telefon.
- **Kemas kini automatik**: app menyemak release `testlab-build-N` terkini dan menawarkan untuk memasangnya.
- **✦ Maya** di bar atas membuka pembantu AI Maya (Claude) dalam portal. Menu ⋮ juga ada **Segerak storan (Box)** dan **Tetapan storan & Box** (perlukan server TestLAB versi Box/Maya).
- Menu ⋮: Muat semula, Laman utama, Buka dalam pelayar, Log keluar & kosongkan sesi, Semak kemas kini.

## Pemasangan
1. Buka halaman Releases di telefon dan muat turun `TestLAB.apk`.
2. Benarkan pemasangan daripada sumber tidak diketahui jika diminta.
3. Buka **TestLAB** dan log masuk dengan nama pengguna & kata laluan portal.

Keperluan: Android 8.0 (API 26) ke atas.

## Tandatangan
APK ditandatangani dengan kunci tetap daripada GitHub Secrets (`LEGALS_KEYSTORE_B64`, `LEGALS_KS_PASS`).
Jika secret tiada, APK ditandatangani dengan kunci sementara dan kemas kini perlu dipasang semula (nyahpasang versi lama dahulu).
