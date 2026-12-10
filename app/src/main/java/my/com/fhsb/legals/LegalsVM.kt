package my.com.fhsb.legals

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class Tab { UTAMA, KONTRAK, CARIAN, SETTING }

sealed class Detail {
    data class Project(val name: String) : Detail()
    data class ClauseView(val clause: Clause) : Detail()
    data class SearchView(val clause: SearchClause) : Detail()
    object Config : Detail()
    data class BoxPicker(val returnTab: Tab) : Detail()
}

class LegalsVM(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)

    var tab by mutableStateOf(Tab.UTAMA)
    var detail by mutableStateOf<Detail?>(null)
    var toast by mutableStateOf<String?>(null)

    // Kontrak semasa & analisis
    var doc by mutableStateOf<DocFile?>(null)
    var contractType by mutableStateOf("Perkhidmatan")
    var ourSide by mutableStateOf("Pelanggan")
    var analysis by mutableStateOf<Analysis?>(null)
    var analyzing by mutableStateOf(false)
    var analysisError by mutableStateOf<String?>(null)
    var filter by mutableStateOf("Semua")
    var decisions by mutableStateOf<Map<String, String>>(emptyMap())

    // Carian
    var query by mutableStateOf("")
    var search by mutableStateOf<SearchResult?>(null)
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)

    // Pangkalan data CSV
    var header by mutableStateOf<List<String>>(emptyList())
    var rows by mutableStateOf<List<Map<String, String>>>(emptyList())
    var csvLoading by mutableStateOf(false)
    var csvMsg by mutableStateOf<String?>(null)
    var opening by mutableStateOf<String?>(null)

    // Muat naik (Setting)
    var upFile by mutableStateOf<DocFile?>(null)
    var upName by mutableStateOf("")
    var upVer by mutableStateOf("v1.0")
    var upYear by mutableStateOf(Calendar.getInstance().get(Calendar.YEAR).toString())
    var upState by mutableStateOf<UploadState>(UploadState.Idle)

    // Kemas kini automatik
    var update by mutableStateOf<Updater.Release?>(null)
    var updating by mutableStateOf<String?>(null)

    // Penyegerakan automatik dengan Box
    var lastSync by mutableStateOf("")
    var newPaths by mutableStateOf<Set<String>>(emptySet())
    private var syncing = false

    init {
        loadCsv(); checkUpdate(false)
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5 * 60 * 1000L)
                loadCsv(silent = true)
            }
        }
    }

    /** Dipanggil apabila app dibuka semula (onResume). */
    fun onResume() { if (!syncing) loadCsv(silent = true) }

    fun isNew(path: String) = path in newPaths
    fun projectHasNew(name: String) = rows.any { it.col("projek", "project") == name && rowPath(it) in newPaths }

    fun checkUpdate(manual: Boolean) = viewModelScope.launch {
        try {
            val r = withContext(Dispatchers.IO) { Updater.latest() }
            if (r != null && r.build > BuildConfig.VERSION_CODE) update = r
            else if (manual) toast = "Anda sudah guna versi terkini (build ${BuildConfig.VERSION_CODE})."
        } catch (e: Exception) { if (manual) toast = "Semakan kemas kini gagal: ${e.message}" }
    }

    fun installUpdate() {
        val r = update ?: return
        val ctx = getApplication<Application>()
        if (!Updater.canInstall(ctx)) { Updater.askPermission(ctx); toast = "Benarkan LEGALS memasang kemas kini, kemudian ketik Kemas kini semula."; return }
        updating = "Memuat turun build ${r.build}…"
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) { Updater.download(ctx, r) }
                Updater.install(ctx, f)
            } catch (e: Exception) { toast = "Kemas kini gagal: ${e.message}" }
            updating = null
        }
    }

    val projects: List<Pair<String, Int>>
        get() = rows.groupBy { it.col("projek", "project").ifBlank { "(Tanpa nama projek)" } }
            .map { it.key to it.value.size }.sortedBy { it.first.lowercase() }

    fun readUri(uri: Uri): DocFile {
        val cr = getApplication<Application>().contentResolver
        var name = "kontrak"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        val mime = cr.getType(uri) ?: guessMime(name)
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception("Fail tidak dapat dibaca")
        if (bytes.size > 30 * 1024 * 1024) throw Exception("Fail melebihi 30 MB")
        return DocFile(name, mime, bytes)
    }

    private fun guessMime(n: String) = when {
        n.endsWith(".pdf", true) -> "application/pdf"
        n.endsWith(".docx", true) -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        n.endsWith(".png", true) -> "image/png"
        n.endsWith(".jpg", true) || n.endsWith(".jpeg", true) -> "image/jpeg"
        n.endsWith(".csv", true) -> "text/csv"
        else -> "text/plain"
    }

    fun pickContract(uri: Uri) = viewModelScope.launch {
        try {
            val d = withContext(Dispatchers.IO) { readUri(uri) }
            useDoc(d)
        } catch (e: Exception) { toast = e.message }
    }

    private fun useDoc(d: DocFile) {
        doc = d; analysis = null; analysisError = null; search = null; searchError = null; decisions = emptyMap()
    }

    fun pickUpload(uri: Uri) = viewModelScope.launch {
        try {
            upFile = withContext(Dispatchers.IO) { readUri(uri) }
            upState = UploadState.Idle
        } catch (e: Exception) { toast = e.message }
    }

    fun analyze() {
        val d = doc ?: return
        analyzing = true; analysisError = null
        viewModelScope.launch {
            try {
                analysis = withContext(Dispatchers.IO) { Claude.analyze(prefs, d, contractType, ourSide) }
                filter = "Semua"; decisions = emptyMap()
            } catch (e: Exception) { analysisError = friendly(e) }
            analyzing = false
        }
    }

    fun runSearch() {
        val d = doc ?: run { searchError = "Pilih kontrak dahulu."; return }
        val q = query.trim()
        if (q.isEmpty()) return
        searching = true; searchError = null
        viewModelScope.launch {
            try {
                search = withContext(Dispatchers.IO) { Claude.search(prefs, d, q) }
            } catch (e: Exception) { searchError = friendly(e) }
            searching = false
        }
    }

    /** Senarai kontrak = fail sebenar dalam folder Box (Tahun/Projek/Versi) + baris CSV. */
    private fun friendly(e: Exception): String {
        val m = e.message ?: ""
        return when {
            e is org.json.JSONException -> "Jawapan tidak lengkap. Sila cuba lagi atau tulis soalan yang lebih khusus."
            m.contains("timeout", true) -> "Sambungan terlalu lama. Semak internet dan cuba lagi."
            m.contains("Unable to resolve host", true) -> "Tiada sambungan internet."
            else -> m.ifBlank { "Ralat tidak diketahui" }
        }
    }

    fun loadCsv(silent: Boolean = false) {
        if (syncing) return
        syncing = true
        if (!silent) csvLoading = true
        csvMsg = null
        viewModelScope.launch {
            val msgs = mutableListOf<String>()
            val scanned = withContext(Dispatchers.IO) {
                try {
                    if (prefs.storageLink.isBlank()) emptyList() else Box.scan(prefs.storageLink, prefs.storagePass)
                } catch (e: Exception) { msgs.add(e.message ?: "Ralat Box"); emptyList() }
            }.filter { !it.name.endsWith(".csv", true) }.map { e ->
                val parts = e.path.split("/")
                val year = if (parts.size >= 3) parts[parts.size - 3] else ""
                val proj = if (parts.size >= 2) parts[parts.size - 2] else e.name.substringBeforeLast('.')
                mapOf(
                    "Tahun" to year, "Nama Projek" to proj,
                    "Versi" to e.name.substringBeforeLast('.'), "Laluan" to e.path,
                    "Tarikh Muat Naik" to e.modified
                )
            }
            val csvRows = withContext(Dispatchers.IO) {
                try {
                    if (prefs.csvLink.isBlank()) emptyList() else {
                        val all = Csv.parse(String(Box.downloadShareFile(prefs.csvLink, prefs.csvPass), Charsets.UTF_8))
                        if (all.isEmpty()) emptyList() else {
                            val h = all.first()
                            all.drop(1).map { r -> h.mapIndexed { i, k -> k to r.getOrElse(i) { "" } }.toMap() }
                        }
                    }
                } catch (e: Exception) { msgs.add("CSV: ${e.message}"); emptyList() }
            }
            val seen = scanned.map { it["Laluan"] }.toSet()
            val all = scanned + csvRows.filter { rowPath(it) !in seen }
            if (all.isNotEmpty() || msgs.isEmpty()) {
                // Tandakan kontrak baharu berbanding senarai yang pernah dilihat
                val known = prefs.knownPaths
                val paths = all.map { rowPath(it) }.filter { it.isNotBlank() }.toSet()
                if (known.isEmpty()) prefs.knownPaths = paths
                else {
                    val fresh = paths - known
                    if (fresh.isNotEmpty()) {
                        newPaths = newPaths + fresh
                        prefs.knownPaths = known + paths
                        if (rows.isNotEmpty()) toast = "${fresh.size} kontrak baharu di Box"
                    }
                }
                rows = all
                lastSync = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date())
            }
            csvMsg = when {
                rows.isEmpty() && msgs.isNotEmpty() -> "Tidak dapat baca senarai kontrak: " + msgs.joinToString("; ")
                rows.isEmpty() -> "Belum ada kontrak. Muat naik melalui SETTING."
                else -> null
            }
            csvLoading = false
            syncing = false
        }
    }

    fun rowPath(r: Map<String, String>): String =
        r.col("laluan", "path", "lokasi", "location").ifBlank { r.col("fail", "file") }

    fun openRow(r: Map<String, String>, target: Tab = Tab.KONTRAK) {
        val path = rowPath(r)
        if (path.isBlank()) { toast = "Lajur laluan fail tiada dalam CSV."; return }
        if (prefs.storageLink.isBlank()) { toast = "Pautan storan kontrak belum diisi."; return }
        opening = path
        viewModelScope.launch {
            try {
                val mod = r.col("tarikh", "date", "modified")
                val bytes = withContext(Dispatchers.IO) { cachedDownload(path, mod) }
                newPaths = newPaths - path
                useDoc(DocFile(path.substringAfterLast('/'), guessMime(path), bytes))
                detail = null; tab = target
                toast = "Kontrak dipilih: ${path.substringAfterLast('/')}"
            } catch (e: Exception) { toast = e.message }
            opening = null
        }
    }

    /** Simpan salinan tempatan; muat turun semula hanya jika fail di Box telah berubah. */
    private fun cachedDownload(path: String, modified: String): ByteArray {
        val dir = java.io.File(getApplication<Application>().filesDir, "box").apply { mkdirs() }
        val key = path.hashCode().toUInt().toString(16)
        val f = java.io.File(dir, key); val meta = java.io.File(dir, "$key.mod")
        if (f.exists() && meta.exists() && modified.isNotBlank() && meta.readText() == modified) return f.readBytes()
        val bytes = Box.download(prefs.storageLink, prefs.storagePass, path)
        f.writeBytes(bytes); meta.writeText(modified)
        return bytes
    }

    fun clean(s: String) = s.trim().replace(Regex("[\\\\/:*?\"<>|]"), "-")

    val newPath: String
        get() {
            val ext = upFile?.name?.substringAfterLast('.', "")?.let { if (it.isNotBlank()) ".$it" else "" } ?: ""
            return "${upYear.trim()}/${clean(upName).ifBlank { "[Nama Projek]" }}/${clean(upVer).ifBlank { "[Versi]" }}$ext"
        }

    val uploadReady get() = upFile != null && upName.isNotBlank() && upVer.isNotBlank() && upYear.isNotBlank()

    fun upload() {
        val f = upFile ?: return
        if (!uploadReady) return
        if (prefs.storageLink.isBlank()) { upState = UploadState.Failed("Pautan storan kontrak belum diisi (Konfigurasi)."); return }
        val path = newPath
        val year = upYear.trim(); val name = clean(upName); val ver = clean(upVer)
        upState = UploadState.Working("Memuat naik ke Box…")
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { Box.upload(prefs.storageLink, prefs.storagePass, path, f.bytes, f.mime) }
                upState = UploadState.Working("Mengemas kini pangkalan data…")
                var note = withContext(Dispatchers.IO) { appendCsv(year, name, ver, f.name, saved) }
                if (saved != path) note = "Box tidak membenarkan cipta folder melalui pautan ini, jadi fail disimpan dengan nama rata. " + note
                upState = UploadState.Done(saved, note)
                loadCsv()
            } catch (e: Exception) { upState = UploadState.Failed(e.message ?: "Ralat") }
        }
    }

    private fun appendCsv(year: String, name: String, ver: String, orig: String, path: String): String {
        if (prefs.csvLink.isBlank()) return "Pangkalan data CSV tidak dikemas kini (pautan belum diisi)."
        return try {
            val text = runCatching { String(Box.downloadShareFile(prefs.csvLink, prefs.csvPass), Charsets.UTF_8) }.getOrDefault("")
            val all = Csv.parse(text)
            val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            val hdr = all.firstOrNull() ?: listOf("Tahun", "Nama Projek", "Versi", "Fail Asal", "Laluan", "Tarikh Muat Naik")
            val row = hdr.map { h ->
                val k = h.lowercase()
                when {
                    k.contains("tahun") || k.contains("year") -> year
                    k.contains("projek") || k.contains("project") -> name
                    k.contains("versi") || k.contains("version") -> ver
                    k.contains("asal") || k.contains("original") -> orig
                    k.contains("laluan") || k.contains("path") || k.contains("lokasi") -> path
                    k.contains("tarikh") || k.contains("date") -> date
                    else -> ""
                }
            }
            val out = StringBuilder()
            (listOf(hdr) + all.drop(1) + listOf(row)).forEach { out.append(Csv.line(it)).append("\r\n") }
            Box.overwriteShareFile(prefs.csvLink, prefs.csvPass, out.toString().toByteArray(Charsets.UTF_8), "text/csv")
            "Pangkalan data CSV dikemas kini."
        } catch (e: Exception) {
            "Fail dimuat naik, tetapi CSV tidak dapat dikemas kini (${e.message}). Pastikan pautan CSV boleh diedit."
        }
    }

    fun resetUpload() { upFile = null; upName = ""; upVer = "v1.0"; upState = UploadState.Idle }

    fun report(share: Boolean, forSearch: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val dn = doc?.name ?: "-"
                    if (forSearch) Report.searchPdf(ctx, search!!, dn, prefs.preparedBy)
                    else Report.analysisPdf(ctx, analysis!!, dn, prefs.preparedBy)
                }
                if (share) Report.share(ctx, f)
                else toast = "Disimpan: " + withContext(Dispatchers.IO) { Report.download(ctx, f) }
            } catch (e: Exception) { toast = "Laporan gagal: ${e.message}" }
        }
    }
}
