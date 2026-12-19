# ANUAR ISD — versi web (portal FHSB Internal Apps)

Paparan yang sama seperti app Android (Tiket 3 Lajur/Senarai, butiran ISD, Notes/Update, laporan,
Analisis, Peta, Pengguna, Notifikasi). Data dikongsi dengan app melalui folder Box yang sama.

* Log masuk: no. telefon + PIN yang sama dengan app (akaun baharu didaftar di sini atau di app; Root luluskan).
* Skop ikut peranan (Root / Admin-A / Admin-B / negeri). Conversations ISD hanya Root & Admin-A.
* Update: tarikh, nota, gambar (kamera/galeri), fail ≤25 MB, status OPEN/CLOSE (Root & Admin-A sahaja).
* Salin Semua dari ISD kekal dibuat oleh app Android (Root / Admin-A, termasuk salinan automatik 15 minit).

## Pasang (Docker)
    unzip anuar-isd-web.zip && cd anuar-isd-web
    # sunting docker-compose.yml: SESSION_SECRET (wajib), COOKIE_SECURE=1 jika https, BASE_PATH jika di bawah laluan portal
    docker compose up -d --build
    # buka http://<server>:8085

Daftarkan dalam FHSB Internal Apps: tajuk "ANUAR ISD", link http(s)://<server>:8085 (atau laluan proxy portal).
