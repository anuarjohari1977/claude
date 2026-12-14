# ANUAR CONSOLE

App Android (WebView) untuk https://platform.claude.com/dashboard dengan 2 akaun berasingan.
Setiap akaun ada proses & storan cookie sendiri, jadi login tak bercampur.

## Build APK (GitHub Actions)
1. Buat repo baru di GitHub (contoh: `anuar-console`).
2. Upload SEMUA fail dalam folder ini (termasuk folder `.github`).
3. Pergi ke tab **Actions** → workflow **Build APK** akan jalan sendiri (atau tekan *Run workflow*).
4. Bila siap (~3-5 minit), buka run tu → bahagian **Artifacts** → muat turun `AnuarConsole-APK`.
5. Unzip, pasang `AnuarConsole.apk` di telefon (benarkan "Install unknown apps").

## Guna
- Tekan kad **Akaun 1** / **Akaun 2** untuk buka. Tekan lama untuk tukar nama.
- Tekan lama ikon app → shortcut terus ke Akaun 1 / Akaun 2 (boleh seret ke home screen).
- Login guna **email**. Login Google disekat oleh Google dalam WebView.
- Link login dari email: salin link → buka app → **Tampal link login** → pilih akaun.
  Atau: Settings → Apps → ANUAR CONSOLE → Open by default → Add links → platform.claude.com,
  supaya link terus tanya akaun mana.
- Menu ⋮: Mod desktop, Salin URL, Buka dalam browser, Log keluar & padam data akaun.

## Nota
Tiada keystore dalam repo. Tanpa secret, APK ditandatangan dengan kunci debug runner,
jadi untuk update mungkin perlu uninstall versi lama dulu.
Untuk kunci tetap: set secrets KEYSTORE_BASE64, KS_PASS, KS_ALIAS di Settings > Secrets > Actions.
