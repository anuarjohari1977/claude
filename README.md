# AnuarJohari_TestLAB — Platform Pengujian Kod Sebelum Production

AnuarJohari_TestLAB ialah portal web untuk menguji skrip **HTML, PHP, Python, MySQL dan PostgreSQL** sebelum dinaikkan ke server production.
Fail disimpan dalam **Box FHSB** (storan utama), dan semua fungsi (sunting, jalankan, pratonton, urus pangkalan data, sejarah ujian)
dibuat melalui pelayar web. **Maya**, pembantu AI yang dikuasakan Claude, boleh menerangkan ralat, membaiki kod dan menulis skrip baharu.

```
 Anda / Maya ──► Box FHSB (box.fhsbatwork.com.my/s/…)  ◄── pindahan sekali dari Google Drive
                         │  ⟳ Segerak Box   ▲ Simpan ke Box
                         ▼                  │
 ┌──────────────────────────── Docker ────────────────────────────┐
 │  portal  :8080   UI web, segerak Box, Python, SQL, AI Maya    │
 │  php-web :8081   Apache + PHP (pratonton halaman & PHP CLI)   │
 │  mysql           MySQL 8.4                                     │
 │  postgres        PostgreSQL 16                                 │
 │            ./workspace  (salinan tempatan fail Box)            │
 └────────────────────────────────────────────────────────────────┘
```

## Baharu: Box FHSB & AI Maya

### Naik taraf server sedia ada (satu arahan)
Dalam folder pemasangan TestLAB di server (folder yang mengandungi `docker-compose.yml`):
```bash
curl -fsSL https://raw.githubusercontent.com/anuarjohari1977/claude/testlab-portal/naiktaraf.sh | bash
```
Skrip ini memuat turun versi terkini dari GitHub, menyimpan salinan sandaran (`backup-TARIKH/`), mengekalkan
`.env`, `secrets/` dan `workspace/`, kemudian menjalankan `docker compose up -d --build`.
Data MySQL/PostgreSQL dan sejarah ujian tidak terjejas.

### Tetapan Box (portal atau app Android)
- **Portal:** Tetapan & Panduan › **Tetapan Box** — pilih *Box FHSB*, tampal pautan kongsi Box, tekan **Simpan & uji sambungan**.
- **App Android:** menu ⋮ › **Tetapan Box** — tetapan yang sama (disimpan di portal).
- Pautan Box mesti membenarkan muat naik. Isi kata laluan jika pautan dilindungi.

### Pindahkan fail Google Drive → Box (sekali sahaja)
1. Pastikan `secrets/service-account.json` (kunci Google lama) masih ada.
2. Tetapan & Panduan › **⇄ Pindah Google Drive → Box**. Laluan folder dikekalkan; fail yang sudah ada di Box (saiz sama) dilangkau.
3. Tekan **⟳ Segerak Box**.

Tiada kunci Google? Guna **⇪ Muat naik workspace → Box** (fail Drive yang sudah ada dalam workspace).

### Cara Box berfungsi
- **⟳ Segerak Box**: fail baharu/berubah dimuat turun (ETag); fail yang dipadam di Box dibuang dari workspace.
- **Simpan ke Box** (editor): suntingan disimpan terus ke Box dan tidak ditimpa pada segerak seterusnya.
- `UPLOAD_REPORTS=true` memuat naik laporan ujian ke `_laporan/` dalam Box.

### AI Maya — dalam app Android sahaja
Kunci API Claude **hanya** dimasukkan dalam app Android TestLAB (menu ⋮ › **Tetapan AI Maya**) dan tidak disimpan di server.
App memanggil Claude terus dari telefon; portal hanya menyediakan arahan dan konteks (fail yang dibuka, output ujian terakhir).
Dalam pelayar biasa, butang Maya tidak dipaparkan.

- **✦ Maya** (bar atas app) atau **✦ Tanya Maya** pada bar status apabila ujian gagal.
- **Terangkan ralat**, **Baiki fail ini** (→ *Guna pembetulan*), **Tulis fail baharu** (→ *Cipta fail*), **Semak keselamatan**, soal jawab umum.
- Cadangan Maya hanya disimpan apabila anda menekan butang, dan perlu diuji dengan butang ujian biasa.

## Apa yang boleh diuji

| Jenis | Fungsi di portal |
|---|---|
| **PHP** | Jalankan (CLI) dengan argumen · Semak sintaks (`php -l`) · Pratonton web melalui Apache · `composer install` · PHPUnit |
| **Python** | Jalankan dengan argumen · Semak sintaks + pyflakes · Pytest · Pasang `requirements.txt` |
| **HTML** | Semakan struktur (html5lib), pautan/aset rosak, id berganda, `alt`, `title`, `lang`, `viewport` · Pratonton web |
| **SQL** | Jalankan fail `.sql` pada MySQL **atau** PostgreSQL, statement demi statement, dengan nombor baris ralat & jadual hasil |
| **Pangkalan data** | Senarai / cipta / padam pangkalan data ujian, lihat jadual, konsol SQL interaktif |
| **Laporan** | Setiap ujian direkod (lulus / gagal / tamat masa), boleh dimuat turun sebagai `.txt`, pilihan muat naik ke `_laporan/` dalam Box |

Output dipaparkan **secara langsung (streaming)** semasa skrip berjalan.

---

## 1. Keperluan

- Server/VM Linux (Ubuntu 22.04/24.04 disyorkan), 2 vCPU, 4 GB RAM
- Docker Engine 24+ dan Docker Compose v2 (`docker compose version`)
- Akses internet semasa `build` (untuk memuat turun imej Docker & pakej)

## 2. Pemasangan

```bash
unzip AnuarJohari_TestLAB.zip && cd AnuarJohari_TestLAB
cp .env.example .env
nano .env            # tukar semua nilai bertanda <<UBAH>>
docker compose up -d --build
```

Buka **http://IP-SERVER:8080** dan log masuk dengan `PORTAL_USER` / `PORTAL_PASSWORD`.

> Padankan versi dengan production dalam `.env`: `PHP_VERSION`, `PYTHON_VERSION`, `MYSQL_VERSION`, `POSTGRES_VERSION`, kemudian `docker compose up -d --build`.

## 3. Google Drive (pilihan: sumber pindahan ke Box, atau storan jika `STORAGE=gdrive`)

Folder storan sudah ditetapkan dalam `.env`:
`GDRIVE_FOLDER_ID=1-nG1PCrNF3iEtwTRjo2Zj7MvI4HzwIiS` (folder **testing-vm-storage**).

Pilih **satu** mod:

### Mod A — Akaun servis (paling mudah, baca sahaja)

1. Buka <https://console.cloud.google.com> → cipta projek (cth. `anuarjohari-testlab`).
2. **APIs & Services → Library** → aktifkan **Google Drive API**.
3. **IAM & Admin → Service Accounts → Create** → selepas dicipta, tab **Keys → Add key → JSON**.
4. Simpan fail JSON sebagai `secrets/service-account.json`.
5. Di Google Drive, klik kanan folder **testing-vm-storage → Share** → tambah e-mel akaun servis (`…@….iam.gserviceaccount.com`) sebagai **Viewer**.
6. `docker compose restart portal` → tekan **⟳ Segerak Drive**.

### Mod B — OAuth akaun Google anda (baca + tulis)

Membolehkan butang **Simpan ke Drive** dan muat naik laporan ujian ke Drive.

1. Google Cloud Console → aktifkan **Google Drive API**.
2. **OAuth consent screen** → External → isi nama aplikasi → tambah e-mel anda sebagai *Test user*.
   *Tip:* tekan **Publish app** (status "In production") supaya token tidak luput setiap 7 hari. Aplikasi peribadi tidak perlu verifikasi; anda hanya akan nampak amaran "unverified" sekali.
3. **Credentials → Create credentials → OAuth client ID → Web application**.
   Authorized redirect URI: `http://localhost:8080/oauth/callback`
4. Dalam `.env`:
   ```
   GDRIVE_AUTH=oauth
   GDRIVE_OAUTH_CLIENT_ID=xxxxxxxx.apps.googleusercontent.com
   GDRIVE_OAUTH_CLIENT_SECRET=xxxxxxxx
   GDRIVE_OAUTH_REDIRECT=http://localhost:8080/oauth/callback
   ```
5. `docker compose up -d` → portal **Tetapan & Panduan → Sambung Google Drive**.

> Google hanya membenarkan redirect `http://` untuk `localhost`. Jika portal dibuka dari komputer lain, sama ada (a) buka portal melalui terowong SSH `ssh -L 8080:localhost:8080 user@server` semasa menyambung kali pertama, atau (b) letak portal di belakang HTTPS (domain) dan guna `https://domain-anda/oauth/callback`.

### Bagaimana segerak berfungsi

- Fail baharu/berubah di Drive dimuat turun ke `./workspace` (dibanding menggunakan MD5, jadi hanya fail berubah dimuat turun).
- Fail yang dipadam di Drive akan dibuang dari workspace.
- Fail yang anda cipta terus di portal (belum ada di Drive) **tidak** disentuh oleh segerak.
- **Perhatian:** suntingan di portal pada fail yang berasal dari Drive akan ditimpa pada segerak seterusnya jika fail di Drive berubah — guna **Simpan ke Drive** (mod OAuth) untuk menyimpan suntingan secara kekal.
- Google Docs → `.txt`, Google Sheets → `.csv`. Segerak automatik: `AUTO_SYNC_SECONDS=120`.

## 4. Aliran kerja bersama Claude

1. Minta Claude menulis skrip dan menyimpannya ke folder Drive **testing-vm-storage** (cth. *"Cipta login.php dan schema.sql, simpan dalam folder testing-vm-storage/projek-login"*).
2. Di portal tekan **⟳ Segerak Drive**.
3. Pilih fail → **Semak sintaks** → **Jalankan** / **Pratonton Web** / **Jalankan SQL**.
4. Jika gagal, salin output ralat kepada Claude untuk dibaiki → simpan semula ke Drive → segerak → uji semula.
5. Naikkan ke production hanya fail yang **LULUS** (rujuk tab **Sejarah Ujian**).

Folder `samples/contoh-ujian` mengandungi contoh untuk setiap jenis ujian.

## 5. Sambungan pangkalan data dari skrip

Skrip PHP & Python menerima pembolehubah persekitaran ini secara automatik:

| MySQL | PostgreSQL |
|---|---|
| `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DATABASE`, `MYSQL_USER`, `MYSQL_PASSWORD` | `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD` |

```php
$pdo = new PDO('mysql:host='.getenv('MYSQL_HOST').';dbname='.getenv('MYSQL_DATABASE').';charset=utf8mb4',
               getenv('MYSQL_USER'), getenv('MYSQL_PASSWORD'));
```
```python
import os, pymysql
db = pymysql.connect(host=os.environ["MYSQL_HOST"], user=os.environ["MYSQL_USER"],
                     password=os.environ["MYSQL_PASSWORD"], database=os.environ["MYSQL_DATABASE"])
```

Dengan cara ini kod yang sama berjalan di production — hanya nilai pembolehubah yang berbeza.

Untuk sambung dengan alat luar (DBeaver, HeidiSQL), buka komen `ports:` bagi `mysql`/`postgres` dalam `docker-compose.yml`.

## 6. Pratonton web (port 8081)

- Halaman HTML/PHP dihidangkan oleh **Apache + mod_php** (sama seperti kebanyakan hosting), `.htaccess` dan `mod_rewrite` aktif, `display_errors` hidup.
- Dilindungi log masuk asas (nama/kata laluan sama dengan portal). Jika pratonton dalam iframe tidak muncul, tekan **Tab baharu ↗** sekali untuk log masuk.
- Jika portal di belakang proksi/domain, tetapkan `PREVIEW_PUBLIC_URL` (cth. `https://preview.domain.my`).

## 7. Keselamatan

AnuarJohari_TestLAB menjalankan kod yang **belum diuji** — anggap ia persekitaran tidak dipercayai:

- Jangan dedahkan port 8080/8081 ke internet awam. Guna firewall (`ufw allow from <IP-pejabat> to any port 8080,8081`) atau VPN/terowong SSH.
- Skrip Python & PHP dijalankan sebagai pengguna `www-data` (bukan root), dengan had masa (`RUN_TIMEOUT`) dan had saiz output.
- Kunci Drive, token OAuth dan pangkalan data portal tidak boleh dibaca oleh skrip ujian.
- Kata laluan dan rahsia MySQL root tidak dihantar ke bekas PHP.
- Jangan guna data production sebenar — guna data ujian.

## 8. Arahan berguna

```bash
docker compose ps                     # status perkhidmatan
docker compose logs -f portal         # log portal
docker compose restart portal         # mula semula portal
docker compose down                   # henti (data kekal)
docker compose down -v                # henti & PADAM semua data DB
docker compose up -d --build          # bina semula selepas tukar versi
```

## 9. Penyelesaian masalah

| Masalah | Penyelesaian |
|---|---|
| Chip **Box · tidak dapat dicapai** | Halakan tetikus pada cip untuk mesej ralat. Semak pautan & kata laluan di Tetapan Box, dan server boleh mencapai box.fhsbatwork.com.my |
| Simpan ke Box gagal (HTTP 403) | Pautan kongsi Box baca sahaja. Dalam Box, edit perkongsian dan benarkan muat naik/edit |
| Chip **Maya · tiada kunci** (dalam app) | App: menu ⋮ › Tetapan AI Maya, masukkan kunci API Claude |
| Maya: HTTP 401 / 404 / 429 | 401 kunci salah · 404 nama model salah (Tetapan AI Maya) · 429 had penggunaan, cuba sebentar lagi |
| Chip "Drive · belum disambung" | Semak `secrets/service-account.json` wujud dan folder dikongsi kepada e-mel akaun servis |
| Segerak: `File not found` / 404 | Folder belum dikongsi kepada akaun servis, atau `GDRIVE_FOLDER_ID` salah |
| MySQL/PostgreSQL ✕ | `docker compose logs mysql` — biasanya kata laluan diubah selepas volume dicipta; guna `docker compose down -v` (memadam data) |
| PHP ✕ | `docker compose logs php-web`; pastikan `RUNNER_TOKEN` sama (ia diambil dari `.env`) |
| Pratonton kosong | Klik **Tab baharu ↗**, log masuk, kembali ke portal |
| Skrip perlu pakej Python lain | Letak `requirements.txt` dalam folder skrip → **📦 Pasang requirements.txt** |
| Skrip PHP perlu pakej Composer | Letak `composer.json` → **📦 composer install** |

## Struktur projek

```
AnuarJohari_TestLAB/
├── docker-compose.yml
├── .env.example
├── portal/            # FastAPI + UI web
│   ├── Dockerfile
│   └── app/ (main.py, gdrive.py, runner.py, sqlexec.py, static/)
├── php/               # Apache + PHP + runner CLI dalaman
├── db-init/           # skrip permulaan MySQL / PostgreSQL
├── samples/           # contoh fail ujian
├── secrets/           # letak service-account.json di sini
└── workspace/         # salinan tempatan fail Drive (dijana)
```
