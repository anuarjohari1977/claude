package com.anuar.isdsync

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Hab utama: Tiket • Analisis • Pengguna • Notifikasi (ikut peranan). */
class ResultActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var photoFile: File? = null
    private val dir by lazy { File(filesDir, "updates").apply { mkdirs() } }
    @Volatile private var tickets = JSONObject()
    @Volatile private var isMaster = false
    @Volatile private var closeReq = JSONObject()
    @Volatile private var updates = JSONObject()
    private var sess: JSONObject? = null

    // ---- Kamera / galeri / scan dokumen ----
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = photoFile
        if (ok && f != null && f.exists()) addImage({ f.inputStream() }) { f.delete() }
    }
    private val gallery = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { u -> addImage({ contentResolver.openInputStream(u)!! }) }
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { u -> addFile(u) }
    }

    /** Salin fail (PDF, Word, Excel, dll.) ke folder update sebagai lampiran baharu. */
    private fun addFile(u: android.net.Uri) {
        Thread {
            try {
                var name = "fail"; var size = -1L
                contentResolver.query(u, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (ni >= 0) name = c.getString(ni) ?: name
                        val si = c.getColumnIndex(android.provider.OpenableColumns.SIZE); if (si >= 0) size = c.getLong(si)
                    }
                }
                if (size > 25L * 1024 * 1024) throw Exception("$name melebihi 25 MB")
                val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").replace(' ', '_').take(80)
                val f = File(dir, "DOC_${stamp()}__$safe")
                contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                js("onPicked(" + JSONObject().put("name", f.name).put("file", true).put("label", safe).put("thumb", "") + ")")
            } catch (e: Exception) { toast("Fail: ${e.message}") }
        }.start()
    }

    private fun mimeOf(n: String): String {
        val ext = n.substringAfterLast('.', "").lowercase()
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "pdf" -> "application/pdf"; else -> "application/octet-stream" }
    }

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages?.forEach { p ->
                addImage({ contentResolver.openInputStream(p.imageUri)!! })
            }
        }
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }
    private fun safe(o: Any) = o.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    private fun decodeScaled(open: () -> InputStream, max: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2
        val bmp = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return null
        val big = maxOf(bmp.width, bmp.height)
        return if (big > max) Bitmap.createScaledBitmap(bmp, bmp.width * max / big, bmp.height * max / big, true) else bmp
    }

    private fun addImage(open: () -> InputStream, done: (() -> Unit)? = null) {
        Thread {
            try {
                val bmp = decodeScaled(open, 1600) ?: throw Exception("gambar tak dapat dibaca")
                val f = File(dir, "IMG_${stamp()}.jpg")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                js("onPicked(" + JSONObject().put("name", f.name).put("thumb", thumbOf(f)) + ")")
            } catch (e: Exception) { toast("Gambar: ${e.message}") }
            done?.invoke()
        }.start()
    }

    private fun thumbOf(f: File): String = try {
        val b = decodeScaled({ f.inputStream() }, 260)
        if (b == null) "" else {
            val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 60, out)
            "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (e: Exception) { "" }

    /** Gambar update: guna salinan tempatan, atau muat turun dari Box. */
    private fun imageFile(name: String): File? {
        val f = File(dir, name)
        if (f.exists()) return f
        val b = Cloud.getBytes(this, name) ?: return null
        f.writeBytes(b); return f
    }

    private fun startCamera() {
        val f = File(dir, "CAM_${stamp()}.jpg"); photoFile = f
        takePhoto.launch(FileProvider.getUriForFile(this, "$packageName.files", f))
    }

    private fun startScan() {
        val opt = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(opt).getStartScanIntent(this)
            .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("Scanner tiada, guna kamera"); startCamera() }
    }

    // ---- Data ----
    private fun rec(id: String) = tickets.optJSONObject("records")?.optJSONObject(id)

    private fun visible(id: String): Boolean {
        val r = rec(id) ?: return false
        return Auth.canSee(sess, r.optString("negeri"), r.optString("daerah"), Dataset.col(r.optJSONObject("cols"), "SUBJECT"))
    }

    private fun buildData(): JSONArray {
        fun ids(k: String) = tickets.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val pend = ids("cur_pending").toSet(); val over = ids("cur_overdue").toSet()
        val all = LinkedHashSet<String>().apply { addAll(ids("cur_pending")); addAll(ids("cur_overdue")); if (isEmpty()) addAll(ids("current")) }
        val idRx = Regex("^\\d{4,8}$"); val colRx = Regex("^Col\\d+$", RegexOption.IGNORE_CASE)
        val data = JSONArray()
        for (id in all) {
            if (!idRx.matches(id) || !visible(id)) continue
            data.put(tkJson(id, pend, over, false) ?: continue)
        }
        return data
    }

    private fun tkJson(id: String, pend: Set<String>, over: Set<String>, gone: Boolean): JSONObject? {
        val colRx = Regex("^Col\\d+$", RegexOption.IGNORE_CASE)
            val r = rec(id) ?: return null
            val cols = r.optJSONObject("cols") ?: JSONObject()
            val clean = JSONObject()
            cols.keys().forEach { k -> if (!colRx.matches(k)) clean.put(k, cols.optString(k)) }
            val ups = updates.optJSONArray(id) ?: JSONArray()
            val mini = JSONArray()
            for (i in 0 until ups.length()) { val u = ups.getJSONObject(i)
                mini.put(JSONObject().put("n", u.optString("n")).put("s", u.optString("status").ifBlank { "OPEN" })
                    .put("t", u.optLong("saved")).put("d", u.optString("date"))) }
            val last = if (ups.length() > 0) ups.getJSONObject(ups.length() - 1) else null
            return JSONObject()
                .put("id", id).put("negeri", r.optString("negeri"))
                .put("sekolah", r.optString("sekolah")).put("daerah", r.optString("daerah"))
                .put("isu", r.optString("isu")).put("cols", clean)
                .put("detail", (r.optJSONObject("detail") ?: JSONObject()).let { d ->
                    // Conversations (E-mel & Notes ISD) hanya untuk Root & Admin-A
                    if (Auth.isRootOrA(sess)) d else JSONObject(d.toString()).apply { remove("conv") } })
                .put("gone", gone).put("last", r.optLong("last"))
                .put("p", !gone && (id in pend || (pend.isEmpty() && over.isEmpty())))
                .put("o", !gone && id in over || !gone && (r.optJSONObject("detail")?.optLong("dueMs") ?: 0L).let { it > 0 && it < System.currentTimeMillis() })
                .put("ws", last?.optString("status")?.ifBlank { "OPEN" } ?: "OPEN")
                .put("unread", r.optBoolean("unread")).put("first", r.optLong("first")).put("ackAt", r.optLong("ackAt"))
                .put("isdImg", r.optJSONArray("isdImg") ?: JSONArray())
                .put("rMs", r.optLong("rMs").takeIf { it > 0 } ?: (r.optJSONObject("detail")?.optLong("respMs") ?: 0L))
                .put("cMs", r.optLong("cMs"))
                .put("cr", closeReq.optJSONObject(id) ?: JSONObject.NULL)
                .put("ups", mini)
    }

    /** Tiket yang sudah keluar dari senarai Pending/Overdue ISD (selesai di ISD), dalam skop pengguna. */
    private fun doneJson(): JSONArray {
        val recs = tickets.optJSONObject("records") ?: return JSONArray()
        fun ids(k: String) = tickets.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val cur = (ids("cur_pending") + ids("cur_overdue")).toSet()
        if (cur.isEmpty()) return JSONArray()
        val idRx = Regex("^\\d{4,8}$"); val out = JSONArray()
        recs.keys().forEach { id -> if (idRx.matches(id) && id !in cur && visible(id)) tkJson(id, emptySet(), emptySet(), true)?.let { out.put(it) } }
        return out
    }
    /** Data ringkas semua tiket (termasuk yang sudah keluar dari senarai ISD) untuk Laporan Prestasi — Master Root. */
    private fun perfJson(): JSONArray {
        val recs = tickets.optJSONObject("records") ?: return JSONArray()
        fun ids(k: String) = tickets.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val cur = (ids("cur_pending") + ids("cur_overdue")).toSet()
        val idRx = Regex("^\\d{4,8}$"); val out = JSONArray()
        recs.keys().forEach { id ->
            if (!idRx.matches(id)) return@forEach
            val r = recs.optJSONObject(id) ?: return@forEach; val d = r.optJSONObject("detail") ?: JSONObject()
            fun pv(vararg ks: String): String { val a = d.optJSONArray("props") ?: return ""
                for (k in ks) for (i in 0 until a.length()) { val x = a.optJSONArray(i) ?: continue
                    if (x.optString(0).equals(k, true) && x.optString(1).let { it.isNotBlank() && it != "-" }) return x.optString(1) }
                return "" }
            val ups = updates.optJSONArray(id) ?: JSONArray(); val mu = JSONArray()
            for (i in 0 until ups.length()) { val u = ups.getJSONObject(i)
                mu.put(JSONObject().put("n", u.optString("n")).put("u", u.optString("u")).put("s", u.optString("status").ifBlank { "OPEN" }).put("t", u.optLong("saved"))
                    .put("dec", u.optBoolean("dec")).put("rq", u.optBoolean("closeReq"))) }
            out.put(JSONObject().put("id", id).put("neg", r.optString("negeri")).put("dae", r.optString("daerah")).put("sek", r.optString("sekolah"))
                .put("sub", Dataset.col(r.optJSONObject("cols"), "SUBJECT"))
                .put("c", r.optLong("cMs").takeIf { it > 0 } ?: d.optLong("createdMs"))
                .put("r", r.optLong("rMs").takeIf { it > 0 } ?: d.optLong("respMs"))
                .put("due", r.optLong("dMs").takeIf { it > 0 } ?: d.optLong("dueMs"))
                .put("cat", pv("Subcategory", "Category")).put("item", pv("Item"))
                .put("kat", pv("Category")).put("skat", pv("Subcategory")).put("rt", pv("Request Type"))
                .put("ups", mu).put("cr", closeReq.optJSONObject(id) ?: JSONObject.NULL).put("cur", id in cur))
        }
        return out
    }

    private fun meta(): JSONObject {
        val s = sess
        val last = tickets.optLong("lastSync")
        val role = Auth.role(s)
        val scope = when (role) {
            "ROOT", "ADMIN_A" -> "Semua negeri"
            "ADMIN_B" -> "Zon ${s?.optString("zone")} • " + (Auth.states(s) ?: emptyList()).joinToString(", ")
            else -> (Auth.states(s) ?: emptyList()).joinToString(", ") +
                Auth.districts(s).takeIf { it.isNotEmpty() }?.let { " • " + it.joinToString(", ") }.orEmpty()
        }
        return JSONObject()
            .put("last", if (last > 0) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(last)) else "-")
            .put("note", intent.getStringExtra("note") ?: "")
            .put("today", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
            .put("name", s?.optString("name")).put("phone", s?.optString("phone"))
            .put("role", role).put("roleName", Auth.ROLES[role] ?: role)
            .put("admin", Auth.isRootOrA(s)).put("root", Auth.isRoot(s))
            .put("scope", scope)
            .put("states", JSONArray(Auth.states(s) ?: listOf("Perak", "Putrajaya", "Melaka", "Negeri Sembilan", "Lain-lain")))
            .put("roles", mapJson(Auth.ROLES))
            .put("targets", mapJson(Notices.TARGETS))
            .put("tab", intent.getStringExtra("tab") ?: "")
            .put("theme", Theme.get(this))
    }

    private fun mapJson(m: Map<String, String>) = JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }

    private fun loadAll() {
        Thread {
            if (!Auth.refresh(this)) { runOnUiThread { goLogin() }; return@Thread }
            sess = Auth.session(this)
            val (t, _, online) = Cloud.getJson(this, Cloud.TICKETS)
            tickets = t ?: if (Auth.isRootOrA(sess)) Dataset.ticketsDoc(Store.load(this)) else JSONObject()
            updates = Cloud.getJson(this, Cloud.UPDATES).first ?: JSONObject()
            closeReq = Cloud.getJson(this, Cloud.CLOSEREQ).first ?: JSONObject()
            val users = if (Auth.isRootOrA(sess)) Auth.listUsers(this) else JSONArray()
            val notices = try { Notices.list(this) } catch (_: Exception) { JSONArray() }
            isMaster = Auth.isMaster(this)
            val m = meta().put("online", online).put("master", isMaster)
            if (isMaster) m.put("perf", perfJson())
            js("init(${safe(buildData())},${safe(m)},${safe(users)},${safe(notices)})")
        }.start()
    }

    private fun goLogin() {
        startActivity(Intent(this, LoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun updatesJson(id: String): JSONArray {
        val ups = updates.optJSONArray(id) ?: return JSONArray()
        val out = JSONArray()
        for (i in ups.length() - 1 downTo 0) {
            val u = ups.getJSONObject(i)
            out.put(JSONObject().put("date", u.optString("date")).put("note", u.optString("note"))
                .put("status", u.optString("status").ifBlank { "OPEN" }).put("n", u.optString("n"))
                .put("saved", SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(u.optLong("saved"))))
                .put("images", u.optJSONArray("images") ?: JSONArray()).put("sn", u.optString("sn"))
                .put("key", u.optLong("saved"))
                .put("edited", if (u.has("edited")) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(u.optLong("edited"))) else "")
                .put("canDel", Auth.isRootOrA(sess) || u.optString("u") == sess?.optString("phone")))
        }
        return out
    }

    inner class Bridge {
        @JavascriptInterface fun open(id: String) {
            if (!Auth.isRootOrA(sess)) { toast("Hanya Root / Admin-A boleh buka ISD"); return }
            startActivity(Intent(this@ResultActivity, DetailActivity::class.java).putExtra("id", id))
        }
        /** Imbas No. Siri notebook: QR atau Barcode (Google code scanner, tanpa kebenaran kamera). */
        @JavascriptInterface fun scanCode(kind: String, target: String) {
            runOnUiThread {
                val b = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
                if (kind == "qr") b.setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE, com.google.mlkit.vision.barcode.common.Barcode.FORMAT_DATA_MATRIX)
                else b.setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODE_128,
                    com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODE_39, com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODE_93,
                    com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODABAR, com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_13,
                    com.google.mlkit.vision.barcode.common.Barcode.FORMAT_EAN_8, com.google.mlkit.vision.barcode.common.Barcode.FORMAT_ITF,
                    com.google.mlkit.vision.barcode.common.Barcode.FORMAT_UPC_A, com.google.mlkit.vision.barcode.common.Barcode.FORMAT_UPC_E,
                    com.google.mlkit.vision.barcode.common.Barcode.FORMAT_PDF417)
                b.enableAutoZoom()
                com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this@ResultActivity, b.build()).startScan()
                    .addOnSuccessListener { bc -> js("onSerial(${JSONObject.quote(target)},${JSONObject.quote(bc.rawValue ?: "")})") }
                    .addOnFailureListener { e -> toast("Imbasan gagal: ${e.message}") }
            }
        }
        @JavascriptInterface fun back() { runOnUiThread { finish() } }
        @JavascriptInterface fun msg(s: String) { toast(s) }
        /** Cari koordinat sekolah / daerah (OpenStreetMap Nominatim), cache dalam Box. Root sahaja. */
        @JavascriptInterface fun geo(json: String) {
            if (!Auth.isRoot(sess)) return
            Thread {
                val items = try { JSONArray(json) } catch (_: Exception) { JSONArray() }
                val (doc, _, online) = Cloud.getJson(this@ResultActivity, Cloud.GEO)
                val cache = doc ?: JSONObject(); val added = JSONObject(); val out = JSONObject()
                fun look(q: String): JSONObject? {
                    val key = q.lowercase().trim()
                    if (cache.has(key)) return cache.optJSONObject(key)?.takeIf { it.has("lat") }
                    var res: JSONObject? = null
                    try {
                        val url = java.net.URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=my&q=" +
                            java.net.URLEncoder.encode("$q, Malaysia", "UTF-8"))
                        val c = url.openConnection() as java.net.HttpURLConnection
                        c.setRequestProperty("User-Agent", "ANUAR-ISD/${BuildConfig.VERSION_NAME} (FHSB internal)")
                        c.connectTimeout = 15000; c.readTimeout = 20000
                        val a = JSONArray(c.inputStream.bufferedReader().readText())
                        if (a.length() > 0) res = JSONObject().put("lat", a.getJSONObject(0).getString("lat").toDouble())
                            .put("lng", a.getJSONObject(0).getString("lon").toDouble())
                    } catch (_: Exception) { }
                    val v = res ?: JSONObject().put("none", true)
                    cache.put(key, v); added.put(key, v)
                    Thread.sleep(1100) // had kadar Nominatim: 1 permintaan sesaat
                    return res
                }
                for (i in 0 until items.length()) {
                    val it = items.getJSONObject(i); val qs = it.optJSONArray("q") ?: JSONArray()
                    // tahap: 0 = sekolah, 1 = daerah, 2 = negeri
                    val lv = it.optJSONArray("lv") ?: JSONArray()
                    for (k in 0 until qs.length()) {
                        val r = look(qs.getString(k)) ?: continue
                        val g = JSONObject().put("lat", r.getDouble("lat")).put("lng", r.getDouble("lng")).put("lvl", lv.optInt(k, 2))
                        out.put(it.getString("id"), g)
                        js("geoPart(${JSONObject.quote(it.getString("id"))},$g)")
                        break
                    }
                    js("geoProgress(${i + 1},${items.length()})")
                }
                js("geoDone(${safe(out)})")
                if (added.length() > 0 && online) try {
                    Cloud.mutate(this@ResultActivity, Cloud.GEO) { d -> added.keys().forEach { k -> d.put(k, added.get(k)) } }
                } catch (_: Exception) { }
            }.start()
        }
        @JavascriptInterface fun setTheme(t: String) { Theme.set(this@ResultActivity, t) }
        @JavascriptInterface fun reload() { loadAll() }
        @JavascriptInterface fun resync() {
            if (!Auth.isRootOrA(sess)) return
            runOnUiThread {
                startActivity(Intent(this@ResultActivity, MainActivity::class.java).putExtra("sync", true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }
        @JavascriptInterface fun isd() {
            if (!Auth.isRootOrA(sess)) return
            runOnUiThread {
                startActivity(Intent(this@ResultActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }
        @JavascriptInterface fun logout() { UserLog.add(this@ResultActivity, "LOG KELUAR"); Auth.logout(this@ResultActivity); runOnUiThread { goLogin() } }
        @JavascriptInterface fun changePin(old: String, new: String) {
            Thread { val e = Auth.changePin(this@ResultActivity, old, new); UserLog.add(this@ResultActivity, "TUKAR PIN", e ?: "berjaya"); toast(e ?: "PIN ditukar") }.start()
        }
        @JavascriptInterface fun rename(name: String) {
            Thread { val e = Auth.rename(this@ResultActivity, name); UserLog.add(this@ResultActivity, "TUKAR NAMA", (e ?: "→ ") + if (e == null) name else ""); toast(e ?: "Nama dikemas kini"); if (e == null) loadAll() }.start()
        }
        @JavascriptInterface fun pick(kind: String) {
            runOnUiThread {
                try { when (kind) { "camera" -> startCamera(); "scan" -> startScan(); "file" -> filePicker.launch("*/*"); else -> gallery.launch("image/*") } }
                catch (e: Exception) { toast("Tak dapat buka: ${e.message}") }
            }
        }
        @JavascriptInterface fun discard(name: String) { File(dir, name).takeIf { it.name.startsWith("IMG_") || it.name.startsWith("DOC_") }?.delete() }
        @JavascriptInterface fun getUpdates(id: String): String = updatesJson(id).toString()
        /** Pratonton lampiran: gambar (1 paparan besar) & PDF (hingga 20 muka surat) sebagai JPEG. */
        @JavascriptInterface fun pdfPreview(namesJson: String) {
            Thread {
                val names = try { JSONArray(namesJson) } catch (_: Exception) { JSONArray() }
                val out = JSONObject()
                for (i in 0 until names.length()) {
                    val n = names.getString(i); val f = imageFile(n) ?: continue
                    val arr = JSONArray()
                    if (!n.lowercase(Locale.US).endsWith(".pdf")) {
                        try {
                            val b = decodeScaled({ f.inputStream() }, 1100)
                            if (b != null) { val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 75, o)
                                out.put(n, JSONObject().put("pages", JSONArray().put("data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP))).put("total", 1)) }
                        } catch (_: Exception) {}
                        continue
                    }
                    try {
                        android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            android.graphics.pdf.PdfRenderer(pfd).use { r ->
                                for (pg in 0 until minOf(20, r.pageCount)) {
                                    r.openPage(pg).use { page ->
                                        val w = 1000; val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                                        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                        bm.eraseColor(android.graphics.Color.WHITE)
                                        page.render(bm, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        val o = ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.JPEG, 70, o); bm.recycle()
                                        arr.put("data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP))
                                    }
                                }
                                out.put(n, JSONObject().put("pages", arr).put("total", r.pageCount))
                            }
                        }
                    } catch (e: Exception) { out.put(n, JSONObject().put("err", "Tidak dapat papar PDF")) }
                }
                js("setPdfPrev(${safe(out)})")
            }.start()
        }
        @JavascriptInterface fun loadThumbs(namesJson: String) {
            Thread {
                val names = try { JSONArray(namesJson) } catch (_: Exception) { JSONArray() }
                val out = JSONObject()
                for (i in 0 until names.length()) { val n = names.getString(i); imageFile(n)?.let { out.put(n, thumbOf(it)) } }
                js("setThumbs(${safe(out)})")
            }.start()
        }
        /** Master Root sahaja: kecilkan semua gambar dalam folder Box ATTACHMENT. */
        @JavascriptInterface fun shrinkBox() {
            if (!isMaster) { toast("Hanya Master Root"); return }
            Thread {
                val files = Cloud.listNames(this@ResultActivity, Cloud.ATT_LINK).filter { it.startsWith("ISD_") }
                var done = 0; var saved = 0L; var changed = 0
                for (n in files) {
                    done++
                    runOnUiThread { web.evaluateJavascript("boxShrinkProg($done,${files.size},$saved)", null) }
                    val b = Cloud.getAtt(this@ResultActivity, n) ?: continue
                    val r = Img.shrink(b)
                    if (r !== b && r.size < b.size) {
                        if (Cloud.putAtt(this@ResultActivity, n, r, "image/jpeg") in 200..299) {
                            saved += (b.size - r.size); changed++
                            try { java.io.File(AttPass.cacheDir(this@ResultActivity), n).writeBytes(r) } catch (_: Exception) {}
                        }
                    }
                }
                val mb = String.format(Locale.US, "%.1f", saved / 1048576.0)
                runOnUiThread { web.evaluateJavascript("boxShrinkDone(${files.size},$changed,${JSONObject.quote(mb)})", null) }
            }.start()
        }

        /** Master Root: penilaian prestasi & bottleneck oleh Claude AI. */
        @JavascriptInterface fun aiEval(system: String, prompt: String) {
            if (!isMaster) { toast("Hanya Master Root"); return }
            Thread {
                try {
                    val p = Prefs.get(this@ResultActivity)
                    val key = p.getString("apikey", "") ?: ""
                    if (key.isBlank()) throw Exception("Claude API key belum ditetapkan (Skrin ISD → Tetapan)")
                    val model = p.getString("model", Prefs.DEFAULT_MODEL)?.ifBlank { Prefs.DEFAULT_MODEL } ?: Prefs.DEFAULT_MODEL
                    val r = ClaudeClient.ask(key, model, system, prompt); UserLog.add(this@ResultActivity, "PENILAIAN AI", "${r.length} aksara")
                    js("onAiEval(${JSONObject.quote(r)},'')")
                } catch (e: Exception) { js("onAiEval('',${JSONObject.quote(e.message ?: "ralat")})") }
            }.start()
        }

        /** Gambar lampiran ISD (dari cache / Box) → lakaran kecil untuk paparan. */
        @JavascriptInterface fun isdImgs(id: String) {
            Thread {
                val names = rec(id)?.optJSONArray("isdImg") ?: JSONArray()
                val out = JSONArray()
                for (i in 0 until names.length()) {
                    val n = names.getString(i)
                    val b = isdImgBytes(n) ?: continue
                    out.put(JSONObject().put("n", n).put("t", n.substringAfter("__")).put("src", scaled(b, 420, 70)))
                }
                runOnUiThread { web.evaluateJavascript("setIsdImgs(${JSONObject.quote(id)},$out)", null) }
            }.start()
        }
        @JavascriptInterface fun isdImgFull(name: String) {
            Thread {
                val b = isdImgBytes(name)
                val src = if (b != null) scaled(b, 1800, 85) else ""
                runOnUiThread { web.evaluateJavascript("showIsdImg(${JSONObject.quote(src)},${JSONObject.quote(name.substringAfter("__"))})", null) }
            }.start()
        }
        @JavascriptInterface fun viewImage(name: String) {
            Thread {
                val f = imageFile(name) ?: run { toast("Fail tak dapat dimuat"); return@Thread }
                runOnUiThread {
                    val uri = FileProvider.getUriForFile(this@ResultActivity, "$packageName.files", f)
                    try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(f.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                    catch (e: Exception) { toast("Tiada app untuk membuka fail ini") }
                }
            }.start()
        }
        @JavascriptInterface fun saveUpdate(id: String, date: String, note: String, status: String, imagesJson: String, sn: String) {
            Thread {
                try {
                    if (!visible(id)) throw Exception("Tiket di luar skop anda")
                    val s = sess ?: throw Exception("Sesi tamat")
                    // Hanya Root / Admin-A boleh tukar status; pengguna lain kekalkan status semasa
                    val cur = updates.optJSONArray(id)?.let { a -> if (a.length() > 0) a.getJSONObject(a.length() - 1).optString("status") else null }?.ifBlank { null } ?: "OPEN"
                    val finalStatus = if (Auth.isRootOrA(s)) (if (status == "CLOSE") "CLOSE" else "OPEN") else cur
                    val picked = try { JSONArray(imagesJson) } catch (_: Exception) { JSONArray() }
                    val names = JSONArray()
                    for (i in 0 until picked.length()) {
                        val src = File(dir, picked.getString(i)); if (!src.exists()) continue
                        val isDoc = src.name.startsWith("DOC_")
                        val nm = if (isDoc) "UPD_${id}_${stamp()}_${i}__" + src.name.substringAfter("__") else "UPD_${id}_${stamp()}_$i.jpg"
                        val dst = File(dir, nm); src.renameTo(dst)
                        val r = Box.upload(this@ResultActivity, nm, dst.readBytes(), mimeOf(nm))
                        if (r != "OK") throw Exception((if (isDoc) "Fail" else "Gambar") + " gagal dihantar ke Box ($r)")
                        names.put(nm)
                    }
                    // Admin-B & pengguna negeri: tarikh sentiasa hari ini (tidak boleh ditukar)
                    val dt = if (Auth.isRootOrA(s)) date else SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    val entry = JSONObject().put("u", s.optString("phone")).put("n", s.optString("name"))
                        .put("date", dt).put("note", note).put("status", finalStatus)
                        .put("images", names).put("saved", System.currentTimeMillis())
                    if (sn.isNotBlank()) entry.put("sn", sn.trim().take(80))
                    updates = Cloud.mutate(this@ResultActivity, Cloud.UPDATES) { d ->
                        val a = d.optJSONArray(id) ?: JSONArray().also { d.put(id, it) }
                        a.put(entry)
                    }
                    UserLog.add(this@ResultActivity, "SIMPAN UPDATE", "status ${entry.optString("status")} • ${note.take(120)}" + (if (names.length() > 0) " • ${names.length()} fail" else ""), id)
                    js("onSaved(${JSONObject.quote(id)},${safe(updatesJson(id))},${safe(buildData())})")
                    val r = Dataset.saveAll(this@ResultActivity, tickets, updates)
                    toast("Update disimpan • dataset CSV " + if (r == "OK") "✔" else "✘ $r")
                } catch (e: Exception) {
                    js("onSaveErr(${JSONObject.quote(e.message ?: "ralat")})")
                }
            }.start()
        }
        /** Admin-B / pengguna negeri: mohon CLOSE tiket (diluluskan oleh Root / Admin-A). */
        @JavascriptInterface fun requestClose(id: String, note: String) {
            Thread {
                try {
                    val s = sess ?: throw Exception("Sesi tamat")
                    if (Auth.isRootOrA(s)) throw Exception("Root / Admin-A boleh terus tukar status")
                    if (!visible(id)) throw Exception("Tiket di luar skop anda")
                    if (note.isBlank()) throw Exception("Catatan kosong")
                    val now = System.currentTimeMillis()
                    var err: String? = null
                    closeReq = Cloud.mutate(this@ResultActivity, Cloud.CLOSEREQ) { d ->
                        if (d.optJSONObject(id)?.optString("st") == "PENDING") { err = "Permohonan sudah dihantar"; return@mutate }
                        d.put(id, JSONObject().put("by", s.optString("phone")).put("n", s.optString("name")).put("time", now)
                            .put("note", note.trim()).put("st", "PENDING"))
                    }
                    if (err != null) throw Exception(err)
                    val cur = updates.optJSONArray(id)?.let { a -> if (a.length() > 0) a.getJSONObject(a.length() - 1).optString("status") else null }?.ifBlank { null } ?: "OPEN"
                    updates = Cloud.mutate(this@ResultActivity, Cloud.UPDATES) { d ->
                        (d.optJSONArray(id) ?: JSONArray().also { d.put(id, it) }).put(JSONObject().put("u", s.optString("phone")).put("n", s.optString("name"))
                            .put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())).put("note", "📨 Mohon CLOSE tiket: " + note.trim())
                            .put("status", cur).put("images", JSONArray()).put("saved", now).put("closeReq", true))
                    }
                    UserLog.add(this@ResultActivity, "MOHON CLOSE", note.take(150), id)
                    js("onCloseReq(${safe(buildData())},${JSONObject.quote("Permohonan CLOSE dihantar kepada Root / Admin-A")})")
                    Dataset.saveAll(this@ResultActivity, tickets, updates)
                } catch (e: Exception) { js("onCloseReq(${safe(buildData())},${JSONObject.quote("Gagal: " + (e.message ?: "ralat"))})") }
            }.start()
        }
        /** Root / Admin-A: luluskan (status CLOSE) atau tolak permohonan CLOSE. */
        @JavascriptInterface fun decideClose(id: String, accept: String, reason: String) {
            Thread {
                try {
                    val s = sess ?: throw Exception("Sesi tamat")
                    if (!Auth.isRootOrA(s)) throw Exception("Hanya Root / Admin-A")
                    val ok = accept == "1"
                    if (!ok && reason.isBlank()) throw Exception("Nyatakan sebab ditolak")
                    val now = System.currentTimeMillis()
                    var err: String? = null
                    closeReq = Cloud.mutate(this@ResultActivity, Cloud.CLOSEREQ) { d ->
                        val r = d.optJSONObject(id) ?: run { err = "Permohonan tiada"; return@mutate }
                        if (r.optString("st") != "PENDING") { err = "Permohonan sudah diproses"; return@mutate }
                        r.put("st", if (ok) "APPROVED" else "REJECTED").put("dBy", s.optString("name")).put("dAt", now).put("reason", reason.trim())
                    }
                    if (err != null) throw Exception(err)
                    val cur = updates.optJSONArray(id)?.let { a -> if (a.length() > 0) a.getJSONObject(a.length() - 1).optString("status") else null }?.ifBlank { null } ?: "OPEN"
                    updates = Cloud.mutate(this@ResultActivity, Cloud.UPDATES) { d ->
                        (d.optJSONArray(id) ?: JSONArray().also { d.put(id, it) }).put(JSONObject().put("u", s.optString("phone")).put("n", s.optString("name"))
                            .put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
                            .put("note", if (ok) "✅ Permohonan CLOSE diluluskan" + (if (reason.isNotBlank()) ": ${reason.trim()}" else "") else "✖ Permohonan CLOSE ditolak: ${reason.trim()}")
                            .put("status", if (ok) "CLOSE" else cur).put("images", JSONArray()).put("saved", now).put("dec", true))
                    }
                    UserLog.add(this@ResultActivity, if (ok) "LULUS CLOSE" else "TOLAK CLOSE", reason.take(150), id)
                    js("onCloseReq(${safe(buildData())},${JSONObject.quote(if (ok) "Diluluskan — tiket #$id CLOSE" else "Permohonan ditolak")})")
                    Dataset.saveAll(this@ResultActivity, tickets, updates)
                } catch (e: Exception) { js("onCloseReq(${safe(buildData())},${JSONObject.quote("Gagal: " + (e.message ?: "ralat"))})") }
            }.start()
        }
        /** Padam satu update (Root/Admin-A: semua; pengguna lain: update sendiri sahaja). */
        @JavascriptInterface fun deleteUpdate(id: String, key: String) {
            Thread {
                try {
                    val s = sess ?: throw Exception("Sesi tamat")
                    val k = key.toLongOrNull() ?: throw Exception("rekod tak sah")
                    var err: String? = null
                    updates = Cloud.mutate(this@ResultActivity, Cloud.UPDATES) { d ->
                        val a = d.optJSONArray(id) ?: run { err = "Update tiada"; return@mutate }
                        val out = JSONArray(); var found = false
                        for (i in 0 until a.length()) {
                            val u = a.getJSONObject(i)
                            if (!found && u.optLong("saved") == k) {
                                if (!Auth.isRootOrA(s) && u.optString("u") != s.optString("phone")) { err = "Hanya boleh padam update sendiri"; return@mutate }
                                found = true; continue
                            }
                            out.put(u)
                        }
                        if (!found) { err = "Update tiada"; return@mutate }
                        if (out.length() == 0) d.remove(id) else d.put(id, out)
                    }
                    if (err != null) throw Exception(err)
                    UserLog.add(this@ResultActivity, "PADAM UPDATE", "", id)
                    js("onSaved(${JSONObject.quote(id)},${safe(updatesJson(id))},${safe(buildData())},'Update dipadam')")
                    Dataset.saveAll(this@ResultActivity, tickets, updates)
                } catch (e: Exception) { js("onSaveErr(${JSONObject.quote(e.message ?: "ralat")})") }
            }.start()
        }
        /** Edit update: pemilik update atau Root / Admin-A. Status hanya boleh ditukar oleh Root / Admin-A. */
        @JavascriptInterface fun editUpdate(id: String, key: String, date: String, note: String, status: String, sn: String) {
            Thread {
                try {
                    val s = sess ?: throw Exception("Sesi tamat")
                    val k = key.toLongOrNull() ?: throw Exception("rekod tak sah")
                    var err: String? = null
                    updates = Cloud.mutate(this@ResultActivity, Cloud.UPDATES) { d ->
                        val a = d.optJSONArray(id) ?: run { err = "Update tiada"; return@mutate }
                        var u: JSONObject? = null
                        for (i in 0 until a.length()) if (a.getJSONObject(i).optLong("saved") == k) { u = a.getJSONObject(i); break }
                        val e = u ?: run { err = "Update tiada"; return@mutate }
                        if (!Auth.isRootOrA(s) && e.optString("u") != s.optString("phone")) { err = "Hanya boleh edit update sendiri"; return@mutate }
                        if (Auth.isRootOrA(s)) e.put("date", date)
                        if (sn.isBlank()) e.remove("sn") else e.put("sn", sn.trim().take(80))
                        e.put("note", note).put("edited", System.currentTimeMillis()).put("editedBy", s.optString("name"))
                        if (Auth.isRootOrA(s)) e.put("status", if (status == "CLOSE") "CLOSE" else "OPEN")
                    }
                    if (err != null) throw Exception(err)
                    UserLog.add(this@ResultActivity, "EDIT UPDATE", note.take(120), id)
                    js("onSaved(${JSONObject.quote(id)},${safe(updatesJson(id))},${safe(buildData())},'Update dikemas kini')")
                    Dataset.saveAll(this@ResultActivity, tickets, updates)
                } catch (e: Exception) { js("onSaveErr(${JSONObject.quote(e.message ?: "ralat")})") }
            }.start()
        }
        /** PDF laporan satu tiket (semua pengguna, tiket dalam skop). */
        @JavascriptInterface fun reportPdf(spec: String, mode: String) {
            Thread {
                try {
                    val f = Pdf.build(this@ResultActivity, JSONObject(spec)); UserLog.add(this@ResultActivity, "PDF LAPORAN TIKET", "${f.name} ($mode)")
                    if (mode == "share") runOnUiThread { Pdf.share(this@ResultActivity, f) }
                    else toast(if (Dataset.writePublic(this@ResultActivity, f.name, f.readBytes(), "application/pdf")) "PDF disimpan: Download/ANUAR ISD/${f.name}" else "Gagal simpan PDF")
                } catch (e: Exception) { toast("PDF: ${e.message}") }
            }.start()
        }
        @JavascriptInterface fun userAction(json: String) {
            Thread {
                val e = Auth.userAction(this@ResultActivity, JSONObject(json))
                try { val a = JSONObject(json); UserLog.add(this@ResultActivity, "PENGGUNA: " + a.optString("op").uppercase(), "${a.optString("phone")} ${a.optString("role")} ${if (a.has("active")) (if (a.optBoolean("active")) "aktif" else "tidak aktif") else ""} ${e ?: ""}".trim()) } catch (_: Exception) {}
                js("onUsers(${safe(Auth.listUsers(this@ResultActivity))},${JSONObject.quote(e ?: "Disimpan")})")
            }.start()
        }
        @JavascriptInterface fun delNotice(id: String) {
            Thread {
                val e = Notices.delete(this@ResultActivity, id); UserLog.add(this@ResultActivity, "PADAM NOTIFIKASI", e ?: id)
                js("onNotices(${safe(Notices.list(this@ResultActivity))},${JSONObject.quote(e ?: "Notifikasi dipadam")})")
            }.start()
        }
        @JavascriptInterface fun ackNotices(idsJson: String) {
            Thread {
                val a = try { JSONArray(idsJson) } catch (_: Exception) { JSONArray() }
                Notices.mark(this@ResultActivity, (0 until a.length()).map { a.getString(it) }, read = true)
            }.start()
        }
        @JavascriptInterface fun sendNotice(title: String, msg: String, target: String) {
            Thread {
                val e = Notices.send(this@ResultActivity, title, msg, target); UserLog.add(this@ResultActivity, "HANTAR NOTIFIKASI", "$target • $title" + (e?.let { " • $it" } ?: ""))
                js("onNotices(${safe(Notices.list(this@ResultActivity))},${JSONObject.quote(e ?: "Notifikasi dihantar")})")
            }.start()
        }
        @JavascriptInterface fun pdf(spec: String, mode: String) {
            if (!Auth.isRootOrA(sess)) return
            Thread {
                try {
                    val f = Pdf.build(this@ResultActivity, JSONObject(spec)); UserLog.add(this@ResultActivity, "PDF", "${f.name} ($mode)")
                    if (mode == "share") runOnUiThread { Pdf.share(this@ResultActivity, f) }
                    else {
                        val ok = Dataset.writePublic(this@ResultActivity, f.name, f.readBytes(), "application/pdf")
                        toast(if (ok) "PDF disimpan: Download/ANUAR ISD/${f.name}" else "Gagal simpan PDF")
                    }
                } catch (e: Exception) { toast("PDF: ${e.message}") }
            }.start()
        }
        /** Rekod tindakan dari paparan (cth. buka tiket, buka tab). */
        @JavascriptInterface fun log(action: String, detail: String, ticket: String) { UserLog.add(this@ResultActivity, action.take(40), detail.take(200), ticket.take(10)) }
        @JavascriptInterface fun getDone() {
            Thread { try { js("onDone(${safe(doneJson())},'')") } catch (e: Exception) { js("onDone([],${JSONObject.quote(e.message ?: "ralat")})") } }.start()
        }
        /** Master Root sahaja: baca log 30 hari terakhir. */
        @JavascriptInterface fun getLog() {
            if (!isMaster) { toast("Hanya Master Root"); return }
            Thread { try { js("onLog(${safe(UserLog.read(this@ResultActivity))},'')") } catch (e: Exception) { js("onLog([],${JSONObject.quote(e.message ?: "ralat")})") } }.start()
        }
        /** Master Root: salinan CSV log ke Download/ANUAR ISD. */
        @JavascriptInterface fun saveLogCsv() {
            if (!isMaster) return
            Thread {
                val a = UserLog.read(this@ResultActivity)
                val sb = StringBuilder("\uFEFF" + UserLog.HEAD.joinToString(",") + "\n")
                for (i in 0 until a.length()) { val r = a.getJSONArray(i); sb.append((0 until r.length()).joinToString(",") { k -> val v = r.optString(k); if (v.contains(',') || v.contains('"')) "\"" + v.replace("\"", "\"\"") + "\"" else v }).append("\n") }
                val n = "ISD_Log_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".csv"
                toast(if (Dataset.writePublic(this@ResultActivity, n, sb.toString().toByteArray(Charsets.UTF_8), "text/csv")) "Log disimpan: Download/ANUAR ISD/$n" else "Gagal simpan log")
            }.start()
        }
        @JavascriptInterface fun exportCsv() {
            Thread { val r = Dataset.saveAll(this@ResultActivity, tickets, updates); UserLog.add(this@ResultActivity, "EKSPORT CSV", r)
                toast("CSV disimpan di Download/ANUAR ISD • Box " + if (r == "OK") "✔" else "✘ $r") }.start()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("goBack()") { r -> if (r != "true") finish() }
    }

    private val pollH = android.os.Handler(android.os.Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            Thread { try { val l = Notices.list(this@ResultActivity); js("onNoticePoll(${safe(l)})") } catch (_: Exception) { }
                // Root / Admin-A: semak permohonan CLOSE baharu (butang Accept Ticket berkelip)
                if (Auth.isRootOrA(sess)) try {
                    val cr = Cloud.getJson(this@ResultActivity, Cloud.CLOSEREQ).first ?: JSONObject()
                    if (cr.toString() != closeReq.toString()) {
                        closeReq = cr; updates = Cloud.getJson(this@ResultActivity, Cloud.UPDATES).first ?: updates
                        js("onCrPoll(${safe(buildData())})")
                    }
                } catch (_: Exception) { }
            }.start()
            pollH.postDelayed(this, 60_000)
        }
    }

    override fun onPause() { super.onPause(); pollH.removeCallbacks(poll); val ac = applicationContext; Thread { UserLog.flush(ac) }.start() }

    override fun onResume() {
        super.onResume()
        pollH.removeCallbacks(poll); pollH.postDelayed(poll, 60_000)
        Updater.check(this, manual = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) UserLog.add(this, "BUKA APP", "v" + BuildConfig.VERSION_NAME)
        CrashLog.install(this)
        sess = Auth.session(this)
        if (sess == null) { goLogin(); return }
        supportActionBar?.hide()
        web = WebView(this)
        web.setBackgroundColor(Theme.bg(this))
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // telefon: paparan sama seperti tablet (viewport 760px dimuatkan ke skrin, zoom dua jari)
        web.settings.useWideViewPort = true
        web.settings.loadWithOverviewMode = true
        web.settings.setSupportZoom(true)
        web.settings.builtInZoomControls = true
        web.settings.displayZoomControls = false
        web.settings.textZoom = 100
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript("applyTheme('${Theme.get(this@ResultActivity)}')", null); loadAll()
            }
        }
        web.loadDataWithBaseURL("https://local.app/", Page.html(this), "text/html", "UTF-8", null)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5)
        Updater.announceIfUpdated(this)
        askBattery()
    }

    /** Minta dikecualikan dari penjimatan bateri supaya notifikasi diterima walaupun app ditutup. */
    private fun askBattery() {
        val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
        val sp = getSharedPreferences("app", MODE_PRIVATE)
        if (pm.isIgnoringBatteryOptimizations(packageName) || sp.getBoolean("askedBattery", false)) return
        sp.edit().putBoolean("askedBattery", true).apply()
        android.app.AlertDialog.Builder(this)
            .setTitle("Terima notifikasi di latar belakang")
            .setMessage("Benarkan ANUAR ISD berjalan di latar belakang (tanpa had bateri) supaya notifikasi diterima walaupun app tidak dibuka.")
            .setPositiveButton("Benarkan") { _, _ ->
                try { startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName"))) }
                catch (_: Exception) { startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
            .setNegativeButton("Nanti", null).show()
    }

    private fun isdImgBytes(n: String): ByteArray? {
        if (!n.startsWith("ISD_") || n.contains("/")) return null
        val f = java.io.File(AttPass.cacheDir(this), n)
        if (f.exists() && f.length() > 0) return f.readBytes()
        val b = Cloud.getAtt(this, n) ?: return null
        try { f.writeBytes(b) } catch (_: Exception) {}
        return b
    }

    private fun scaled(b: ByteArray, max: Int, q: Int): String {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var ss = 1; while (maxOf(o.outWidth, o.outHeight) / ss > max * 2) ss *= 2
        val bm = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = ss }) ?: return ""
        val k = max.toFloat() / maxOf(bm.width, bm.height)
        val sb = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(bm, (bm.width * k).toInt().coerceAtLeast(1), (bm.height * k).toInt().coerceAtLeast(1), true) else bm
        val out = java.io.ByteArrayOutputStream(); sb.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, out)
        return "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }
}
