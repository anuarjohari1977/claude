# ANUAR PLAN

Apps Android untuk planning kerja — timeplan, susun atur tugasan, analisis automatik dan Claude API (cloud) untuk jana struktur plan, cadangan dan dokumen planning lengkap berdasarkan dokumen rujukan.

Disediakan oleh: KHAIRUL ANUAR JOHARI

## Fungsi
| Tab | Fungsi |
|---|---|
| Projek | Senarai projek, objektif, skop, tarikh sasaran, skor kesihatan |
| Tugasan | Susun atur ikut fasa, keterangan, PIC, keutamaan, kebergantungan, kemajuan %, durasi auto (hari kalendar / hari kerja / jam) |
| Timeplan | Carta Gantt (Hari/Minggu/Bulan), garis "Hari ini", anak panah kebergantungan, carta jam vs tarikh (kapasiti), jadual durasi, eksport CSV |
| Analisis | Analisis automatik masa nyata: kemajuan sebenar vs dirancang, SPI, tugasan lewat, konflik kebergantungan, beban PIC berlebihan, laluan kritikal, 7 hari akan datang |
| AI Cloud | Muat naik dokumen rujukan (PDF, DOCX, XLSX, PPTX, gambar, TXT/CSV). Claude: Jana struktur plan (boleh terus import ke tugasan), Analisis AI, Cadangan & usulan, Dokumen planning lengkap. Eksport PDF / Word / MD / Kongsi |

Tetapan (⚙): Claude API key, model, hari cuti mingguan, jam kerja sehari, cuti umum, sandaran/pulih data.

## Build APK
Branch `anuar-plan` dalam repo `anuarjohari1977/claude`. Setiap push ke branch ini membina APK secara automatik:
- APK: Releases → `anuarplan-build-N` → `ANUAR_PLAN.apk`
- Log build: branch `anuarplan-build-logs` (`status.txt`, `errors.txt`)
- Ditandatangani dengan kunci tetap (secret LEGALS) supaya kemas kini boleh dipasang terus.
- App menyemak release baharu secara automatik semasa dibuka (⚙ → Semak kemas kini).

## Struktur
```
app/src/main/java/com/anuar/plan/MainActivity.kt   WebView + simpan fail, cetak PDF, kongsi
app/src/main/assets/index.html, style.css, app.js  UI & logik
app/src/main/assets/jszip.min.js                   baca DOCX/XLSX/PPTX
.github/workflows/build.yml                        build APK automatik
```
Data disimpan dalam telefon (localStorage + IndexedDB). API key tidak dimasukkan dalam sandaran.
