# ANUAR ISD

Android app (WebView) untuk isd.moe.gov.my (ManageEngine ServiceDesk Plus).

- **Login automatik**: isi username, password dan domain (KPM), kemudian tekan Log in.
- **Salin Semua**: ambil semua baris dalam jadual yang sedang dibuka (cth. Requests Overdue), pergi ke page seterusnya secara automatik sehingga habis ("1 - 25 of 72"), buang rekod berulang ikut ID, kemudian:
  - salin ke clipboard (format tab, boleh paste terus ke Excel)
  - simpan `Download/ISD_Overdue_yyyyMMdd_HHmm.csv`
  - muat naik CSV ke folder Box (link kongsi FHSB, boleh tukar dalam "Akaun")
- Butang **Export** dalam ISD juga boleh muat turun fail.
- Akaun disimpan encrypted dalam telefon (EncryptedSharedPreferences). Tiada password dalam source code.

## Build
Push ke GitHub → tab Actions → "Build APK" → muat turun artifact `ANUAR-ISD-apk`.

## Cara guna
1. Buka app → masukkan username/password/domain dalam dialog "Akaun".
2. App login sendiri. Buka widget **Requests Overdue**.
3. Tekan **Salin Semua**.

## v2 — Pending Requests ikut negeri
- **Salin Semua**: klik "Pending Requests" di Home, salin semua page, dedupe ikut ID.
- Tiket baru: ambil butiran (site/jabatan/penerangan) dan hantar ke Claude API untuk asingkan negeri: Perak, Putrajaya, Melaka, Negeri Sembilan (lain → Lain-lain). Tiket lama tak dihantar semula.
- **Paparan**: kad tiket dengan tab negeri, kiraan dan carian. Tekan kad → buka tiket dalam ISD.
- CSV (dengan lajur Negeri) ke clipboard, Download dan Box.
- **Auto-update**: app semak GitHub release `anuar-isd-v1.N` setiap kali dibuka.
