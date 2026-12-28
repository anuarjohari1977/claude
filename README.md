# AnuarDoc AI — intelligent office app for Android

Futuristic Android app to **create, edit, scan and translate** documents, with **Claude** as the built-in assistant ("✦ Intelligence" orb button).

| Type | What you can do |
|---|---|
| **PDF** | View, add text, draw, highlight, rectangles, white-out, signature/stamp, rotate / reorder / delete pages, add blank pages, merge PDFs, pictures → PDF, AI: PDF → Word, tables → Excel, form-filling help |
| **Word (.docx)** | Rich editor (headings, bold/italic/underline, colours, lists, alignment, tables, images, links), export DOCX / PDF / HTML / TXT |
| **Excel (.xlsx, .xls, .csv, .ods)** | Grid editor with live formulas (SUM, IF, VLOOKUP…), multiple sheets, insert/delete rows & columns, sort, AutoSum, export XLSX / CSV / ODS / PDF |
| **Slides (.pptx)** | Slide editor with 6 layouts & 5 themes, pictures, speaker notes, presenter mode, export PPTX / PDF; opens existing PPTX (simplified) |
| **draw.io** | Full diagrams.net editor (needs internet), save .drawio, export PNG/SVG |
| **Scan & pictures** | Google ML Kit document scanner (edge detection, crop, multi-page) → PDF, AI OCR → Word, translate → Word, tables → Excel |

### ✦ Intelligence (Claude)
- **Recommend** — analyses the open file and recommends what to do: translation (detects the language), proofreading, formal tone, simplification, converting to another file type, etc. Each card has a one-tap **Apply** button.
- **Translate** into Bahasa Melayu, English, 中文, தமிழ், العربية, Indonesian, Japanese, Korean, Thai, Vietnamese, French, German, Spanish, Hindi — keeping the formatting of Word files, spreadsheet cells, slides and diagram labels.
- Proofread, formal tone, simplify, summarise, key points, chat about the file, "Undo" for every AI change.
- **Create with Intelligence** — describe a document, spreadsheet, slide deck or diagram and Claude builds it.

### 🖨 Printing
- **Print** button (🖨) on top of every editor: Word, Excel, Slides, PDF, scans/pictures and draw.io diagrams.
- **Print** tile on the home screen: pick any PDF, picture, Word, Excel or PowerPoint file from the phone and print it.
- **Print** in the Cloud and Library file menus.
- Uses the Android print service: choose a Wi-Fi / Mopria printer, or **Save as PDF**.

### ⟳ Automatic updates
- The app checks the GitHub **Releases** of the repository it was built from (automatically, at most every 6 hours, when the app opens) and offers **Update now**.
- It downloads the new APK and opens the Android installer; documents and settings are kept.
- First time only: Android asks to allow "Install unknown apps" for AnuarDoc.
- **Settings → App updates**: check manually, change the repository, or add a GitHub token if the repository is private.
- Every build gets a number above 100 (`v1.0.101`, `v1.0.102`, …), so new builds always install over older ones.

### ☁ Cloud folder
The default share link is not stored in the code: the build reads it from the repository secret `NOVA_CLOUD_URL` (or `cloudUrl` in the private `keystore/keystore.properties`). You can always change it in **Settings → Cloud**.
Browse, open, upload, create folders, rename, delete, and **Save** writes the file straight back to the same place.
Works with Nextcloud and ownCloud public links. **To save into the folder, the link owner must enable "Allow upload and editing"** on that share; if the link has a password, enter it in Settings.

---

## Get the APK automatically (no Android Studio needed)

The repository contains a GitHub Actions workflow (`.github/workflows/build-apk.yml`) that builds a **signed, installable APK on every push** and publishes it as a **GitHub Release**.

1. Create a new repository on GitHub (private is recommended).
2. Upload the contents of this folder (keep the `.github` folder!). From a computer: `git init && git add . && git commit -m "AnuarDoc AI" && git branch -M main && git remote add origin https://github.com/<you>/<repo>.git && git push -u origin main`.
   On a phone you can use the GitHub website: *Add file → Upload files*, then upload the unzipped folder.
3. Open the **Actions** tab — the build starts by itself (about 4–6 minutes).
4. Open **Releases** → download `AnuarDocAI-v1.0.N.apk` on your phone → tap to install (allow "Install unknown apps" when Android asks).

Every later change you push produces a new release with a higher version number, which installs as an update (same signing key).

### First launch
1. Tap ⚙ **Settings** → paste your **Anthropic API key** (create one at console.anthropic.com → API keys) → **Test connection**.
2. Pick the model (Claude Sonnet 5.5 recommended; Opus 5.5 for hardest tasks; Haiku 5.5 cheapest) and your default translation language.
3. **Test cloud** to confirm the share link works.

### Signing key
Every build must be signed with the **same** key, otherwise Android refuses to install it as an update.
The key is private and is **never committed**: the build reads it from 4 repository secrets
(*Settings → Secrets and variables → Actions*): `NOVA_KEYSTORE_BASE64`, `NOVA_KEYSTORE_PASSWORD`, `NOVA_KEY_ALIAS`, `NOVA_KEY_PASSWORD`.
In a private copy of the project, the `keystore/` folder (key + `keystore.properties`) is used instead.

### Build locally (optional)
Android Studio (Ladybug or newer) → *Open* this folder → *Build → Build APK(s)*, or `./gradlew assembleRelease` with JDK 17 and the Android SDK.

---

## Architecture
- `app/src/main/java/.../MainActivity.kt` — WebView host serving the UI from `assets/www` on a secure local origin; Android 15 edge-to-edge insets; "Open with / Share to NovaDoc".
- `app/src/main/java/.../NativeBridge.kt` — native powers for the UI: HTTP without CORS limits (OkHttp: Claude API + WebDAV), file open/save (Storage Access Framework), ML Kit document scanner, Android print → PDF, sharing, private library storage.
- `assets/www/js` — app UI: `core.js` (bridge, router, UI kit), `cloud.js` (WebDAV), `ai.js` (Claude client + Intelligence panel), `editors/*.js` (pdf, docx, sheet, slides, drawio, scan).
- Bundled open-source libraries: pdf.js, pdf-lib, mammoth, docx, SheetJS, hot-formula-parser, PptxGenJS, JSZip, marked, DOMPurify.

## Known limitations
- Word import keeps text, headings, lists, tables and images; headers/footers, text boxes and complex page layout are simplified.
- PowerPoint import keeps titles, bullet text, the first picture and notes per slide; original layouts/animations are simplified into the NovaDoc themes.
- The PDF editor adds content on top of pages (it does not re-flow existing text). Use white-out + text for small corrections, or **PDF → Word (AI)** for full edits. White-out is visual only, not secure redaction.
- The draw.io editor and all AI features need an internet connection. The scanner needs Google Play services.
