# LEGALS — FHSB Contract Search (Android)

App Android untuk Jabatan Undang-undang FHSB: semak kontrak, cari klausa berkaitan isu berbangkit, muat naik kontrak ke Box syarikat, dan jana laporan PDF yang boleh dimuat turun atau dikongsi.

## Muat turun APK
APK dibina automatik oleh GitHub Actions setiap kali kod ditolak ke cawangan `legals-app`.
Ambil `LEGALS.apk` terkini di halaman **Releases**.

## Persediaan dalam app (SETTING › ikon gear › Konfigurasi)
- Kunci API Claude
- Pautan Box storan kontrak (folder kongsi, mesti benarkan muat naik)
- Pautan Box pangkalan data CSV (fail kongsi, mesti benarkan edit)
- Kata laluan pautan (jika ada)

Pautan Box storan kontrak dan CSV sudah diisi secara lalai. Kunci API Claude tidak disimpan dalam kod ini.

## Struktur fail di Box
Fail yang dimuat naik dinamakan semula sebagai `Tahun/Nama Projek/Versi.ext`
dan satu baris ditambah ke CSV: `Tahun, Nama Projek, Versi, Fail Asal, Laluan, Tarikh Muat Naik`.
