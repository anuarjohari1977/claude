package com.anuar.inkdoc

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.exifinterface.media.ExifInterface
import com.anuar.inkdoc.core.DocStore
import com.anuar.inkdoc.core.HandwritingRecognizer
import com.anuar.inkdoc.export.DocxExporter
import com.anuar.inkdoc.export.DrawioExporter
import com.anuar.inkdoc.export.PdfExporter
import com.anuar.inkdoc.model.Element
import com.anuar.inkdoc.model.InkDocument
import com.anuar.inkdoc.model.TextEl
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), CanvasView.Listener {

    companion object {
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        private val ACCENT = Color.parseColor("#00E5FF")
        private val PANEL2 = Color.parseColor("#16213F")
    }

    private lateinit var canvasView: CanvasView
    private lateinit var tvStatus: TextView
    private lateinit var tvPage: TextView
    private lateinit var recognizer: HandwritingRecognizer
    private val modeButtons = mutableMapOf<CanvasView.Mode, TextView>()
    private val colorButtons = mutableListOf<Pair<Int, TextView>>()
    private var widthButton: TextView? = null
    private var pendingBytes: ByteArray? = null
    private val density by lazy { resources.displayMetrics.density }

    private val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { writePending(it) }
    private val saveDocx = registerForActivityResult(ActivityResultContracts.CreateDocument(DOCX_MIME)) { writePending(it) }
    private val saveDrawio = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { writePending(it) }
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { addImageFromUri(it) } }

    // =====================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        canvasView = findViewById(R.id.canvas)
        tvStatus = findViewById(R.id.tvStatus)
        canvasView.listener = this

        recognizer = HandwritingRecognizer { msg -> runOnUiThread { tvStatus.text = msg } }
        canvasView.recognizer = recognizer

        DocStore.load(this)?.let { canvasView.loadDocument(it) }
        buildTopBar()
        buildModes()
        buildActions()
        selectMode(CanvasView.Mode.AUTO)
        updatePage()

        val lang = getPreferences(MODE_PRIVATE).getString("lang", "en-US") ?: "en-US"
        startRecognizer(lang)
        handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_SEND && i.type?.startsWith("image/") == true) {
            IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.let { addImageFromUri(it) }
        }
    }

    private fun startRecognizer(tag: String) {
        canvasView.doc.language = tag
        recognizer.setLanguage(tag) { canvasView.convertPendingNow() }
    }

    override fun onPause() {
        super.onPause()
        canvasView.convertPendingNow()
        val snapshot = canvasView.doc.pages.map { it.toList() }
        val lang = canvasView.doc.language
        val ctx = applicationContext
        Thread { try { DocStore.save(ctx, snapshot, lang) } catch (_: Exception) { } }.start()
    }

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }

    // =====================================================================
    // UI building
    // =====================================================================

    private fun dp(v: Int) = (v * density).toInt()

    private fun chip(label: String, onClick: (View) -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.setTextColor(Color.parseColor("#E6F1FF"))
        tv.textSize = 13f
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(12), dp(8), dp(12), dp(8))
        tv.background = chipBg(false)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(3), dp(2), dp(3), dp(2))
        tv.layoutParams = lp
        tv.setOnClickListener { v -> onClick(v) }
        return tv
    }

    private fun chipBg(active: Boolean): GradientDrawable = GradientDrawable().apply {
        cornerRadius = 14f * density
        setColor(if (active) Color.parseColor("#1A00E5FF") else PANEL2)
        setStroke(dp(if (active) 2 else 1), if (active) ACCENT else Color.parseColor("#2A3A66"))
    }

    private fun buildTopBar() {
        val bar = findViewById<LinearLayout>(R.id.topBar)
        val title = TextView(this).apply {
            text = "◢ INKDOC"
            setTextColor(ACCENT)
            textSize = 16f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        bar.addView(title)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(chip("◀") { canvasView.goToPage(canvasView.pageIndex - 1); updatePage() })
        tvPage = TextView(this).apply { setTextColor(Color.WHITE); textSize = 13f; setPadding(dp(4), 0, dp(4), 0) }
        bar.addView(tvPage)
        bar.addView(chip("▶") { canvasView.goToPage(canvasView.pageIndex + 1); updatePage() })
        bar.addView(chip("☰") { showMenu(it) })
        bar.addView(chip("⇪ Simpan") { showExportMenu(it) }.apply { setTextColor(ACCENT) })
    }

    private fun buildModes() {
        val row = findViewById<LinearLayout>(R.id.toolsModes)
        val modes = listOf(
            CanvasView.Mode.AUTO to "✨ Auto",
            CanvasView.Mode.HANDWRITE to "✍ Tulis→Teks",
            CanvasView.Mode.SHAPE to "◻ Bentuk",
            CanvasView.Mode.FREE to "✏ Bebas",
            CanvasView.Mode.SELECT to "☝ Pilih/Alih",
            CanvasView.Mode.ERASE to "⌫ Pemadam",
            CanvasView.Mode.TYPE to "T Taip"
        )
        for ((m, label) in modes) {
            val b = chip(label) { selectMode(m) }
            modeButtons[m] = b
            row.addView(b)
        }
    }

    private fun buildActions() {
        val row = findViewById<LinearLayout>(R.id.toolsActions)
        val colors = listOf("#111111", "#1565C0", "#C62828", "#2E7D32", "#6A1B9A", "#EF6C00")
        for (hex in colors) {
            val c = Color.parseColor(hex)
            val dot = TextView(this)
            val size = dp(30)
            dot.layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(dp(3), 0, dp(3), 0) }
            dot.setOnClickListener {
                canvasView.penColor = c
                canvasView.recolorSelected(c)
                refreshColors()
            }
            colorButtons.add(c to dot)
            row.addView(dot)
        }
        refreshColors()
        widthButton = chip("") { cycleWidth() }
        row.addView(widthButton)
        refreshWidth()
        row.addView(chip("↶") { canvasView.undo() })
        row.addView(chip("↷") { canvasView.redo() })
        row.addView(chip("🖼 Gambar") { pickImage.launch("image/*") })
        row.addView(chip("📋 Tampal") { pasteFromClipboard() })
        row.addView(chip("Aa Tukar teks") { canvasView.convertAllInkOnPage() })
        row.addView(chip("◇ Kemas bentuk") { canvasView.beautifyShapesOnPage() })
        row.addView(chip("🗑 Buang") {
            if (!canvasView.deleteSelected()) toast("Pilih objek dahulu (☝ Pilih/Alih)")
        })
    }

    private fun refreshColors() {
        for ((c, v) in colorButtons) {
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                setStroke(dp(if (c == canvasView.penColor) 3 else 1), if (c == canvasView.penColor) ACCENT else Color.parseColor("#2A3A66"))
            }
        }
    }

    private val widths = floatArrayOf(2.5f, 4f, 7f, 12f)

    private fun cycleWidth() {
        val i = widths.indexOfFirst { it == canvasView.penWidth }
        canvasView.penWidth = widths[(i + 1) % widths.size]
        refreshWidth()
    }

    private fun refreshWidth() {
        val i = widths.indexOfFirst { it == canvasView.penWidth }.coerceAtLeast(0)
        widthButton?.text = "Tebal ${"●".repeat(i + 1)}"
    }

    private fun selectMode(m: CanvasView.Mode) {
        canvasView.mode = m
        for ((mode, b) in modeButtons) {
            val active = mode == m
            b.background = chipBg(active)
            b.setTextColor(if (active) ACCENT else Color.parseColor("#E6F1FF"))
        }
        tvStatus.text = when (m) {
            CanvasView.Mode.AUTO -> "Auto: tulisan → teks digital, lakaran besar → garisan/kotak/bulatan kemas"
            CanvasView.Mode.HANDWRITE -> "Tulis→Teks: semua tulisan ditukar kepada teks digital"
            CanvasView.Mode.SHAPE -> "Bentuk: lukis garisan, kotak atau bulatan — ia dikemaskan terus"
            CanvasView.Mode.FREE -> "Bebas: lukisan tangan kekal seperti dilukis (contoh: tandatangan)"
            CanvasView.Mode.SELECT -> "Pilih: ketik objek untuk alih; seret bulatan di bucu untuk ubah saiz; ketik teks terpilih untuk edit"
            CanvasView.Mode.ERASE -> "Pemadam: sapu objek untuk padam"
            CanvasView.Mode.TYPE -> "Taip: ketik di mana-mana untuk tambah/edit teks"
        }
    }

    private fun updatePage() {
        tvPage.text = "${canvasView.pageIndex + 1}/${canvasView.pageCount()}"
    }

    // =====================================================================
    // Menus
    // =====================================================================

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "➕ Halaman baru")
        pm.menu.add(0, 2, 1, "🗑 Padam halaman ini")
        pm.menu.add(0, 3, 2, "📄 Dokumen baru")
        pm.menu.add(0, 4, 3, "🌐 Bahasa tulisan: English")
        pm.menu.add(0, 5, 4, "🌐 Bahasa tulisan: Bahasa Melayu")
        pm.menu.add(0, 6, 5, "⤢ Zum semula")
        pm.menu.add(0, 7, 6, "⏱ Kelajuan tukar teks")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> { canvasView.addPage(); updatePage() }
                2 -> confirm("Padam halaman ini?") { canvasView.deletePage(); updatePage() }
                3 -> confirm("Mula dokumen baru? Dokumen semasa akan dibuang.") {
                    canvasView.loadDocument(InkDocument().also { it.language = canvasView.doc.language }); updatePage()
                }
                4 -> setLang("en-US")
                5 -> setLang("ms-MY")
                6 -> canvasView.resetZoom()
                7 -> chooseDelay()
            }
            true
        }
        pm.show()
    }

    private fun setLang(tag: String) {
        getPreferences(MODE_PRIVATE).edit().putString("lang", tag).apply()
        startRecognizer(tag)
    }

    private fun chooseDelay() {
        val labels = arrayOf("Cepat (0.8 s)", "Biasa (1.3 s)", "Perlahan (2.5 s)")
        val values = longArrayOf(800L, 1300L, 2500L)
        AlertDialog.Builder(this)
            .setTitle("Tukar ke teks selepas berhenti menulis")
            .setItems(labels) { _, i -> canvasView.convertDelayMs = values[i] }
            .show()
    }

    private fun showExportMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "📕 Simpan PDF")
        pm.menu.add(0, 2, 1, "📘 Simpan Word (.docx)")
        pm.menu.add(0, 3, 2, "🟦 Buka dalam Google Docs")
        pm.menu.add(0, 4, 3, "🔷 Simpan draw.io (.drawio)")
        pm.menu.add(0, 5, 4, "📤 Kongsi PDF")
        pm.setOnMenuItemClickListener { item ->
            canvasView.convertPendingNow()
            when (item.itemId) {
                1 -> export("PDF") { PdfExporter.export(it) }.then { savePdf.launch("${baseName()}.pdf") }
                2 -> export("Word") { DocxExporter.export(it) }.then { saveDocx.launch("${baseName()}.docx") }
                3 -> export("Google Docs") { DocxExporter.export(it) }.then { openInGoogleDocs(it) }
                4 -> export("draw.io") { DrawioExporter.export(it, "Halaman") }.then { saveDrawio.launch("${baseName()}.drawio") }
                5 -> export("PDF") { PdfExporter.export(it) }.then { shareFile(it, "${baseName()}.pdf", "application/pdf") }
            }
            true
        }
        pm.show()
    }

    private fun baseName() = "InkDoc_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())

    /** Runs an exporter in the background, then hands the bytes to [Job.then] on the UI thread. */
    private inner class Job(private val label: String, private val work: (List<List<Element>>) -> ByteArray) {
        fun then(next: (ByteArray) -> Unit) {
            tvStatus.text = "Menyediakan $label…"
            val pages = canvasView.doc.pages.map { it.toList() }
            Thread {
                try {
                    val bytes = work(pages)
                    runOnUiThread {
                        pendingBytes = bytes
                        tvStatus.text = "✓ $label sedia — pilih tempat simpan"
                        next(bytes)
                    }
                } catch (e: Throwable) {
                    runOnUiThread { tvStatus.text = "Gagal eksport $label: ${e.message}" }
                }
            }.start()
        }
    }

    private fun export(label: String, work: (List<List<Element>>) -> ByteArray) = Job(label, work)

    private fun writePending(uri: Uri?) {
        val bytes = pendingBytes ?: return
        pendingBytes = null
        if (uri == null) { tvStatus.text = "Simpan dibatalkan"; return }
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            tvStatus.text = "✓ Disimpan"
            toast("Disimpan ✓")
        } catch (e: Exception) {
            tvStatus.text = "Gagal simpan: ${e.message}"
        }
    }

    private fun cacheFile(bytes: ByteArray, name: String): Uri {
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, name)
        f.writeBytes(bytes)
        return FileProvider.getUriForFile(this, "$packageName.files", f)
    }

    private fun openInGoogleDocs(bytes: ByteArray) {
        pendingBytes = null
        val uri = cacheFile(bytes, "${baseName()}.docx")
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, DOCX_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setPackage("com.google.android.apps.docs.editors.docs")
        try {
            startActivity(view)
            AlertDialog.Builder(this)
                .setTitle("Google Docs")
                .setMessage("Dokumen dibuka dalam Google Docs.\n\nUntuk jadikan Google Doc sebenar: ketik ⋮ → \"Simpan sebagai Google Docs\" (Save as Google Docs). Ia akan disimpan dalam Google Drive anda.")
                .setPositiveButton("OK", null)
                .show()
        } catch (e: ActivityNotFoundException) {
            toast("App Google Docs tiada — pilih Google Drive untuk muat naik")
            val send = Intent(Intent.ACTION_SEND)
                .setType(DOCX_MIME)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "Hantar ke Google Drive / Docs"))
        }
    }

    private fun shareFile(bytes: ByteArray, name: String, mime: String) {
        pendingBytes = null
        val uri = cacheFile(bytes, name)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Kongsi"))
    }

    // =====================================================================
    // Images & clipboard
    // =====================================================================

    private fun pasteFromClipboard() {
        val cm = getSystemService(ClipboardManager::class.java)
        val clip = cm?.primaryClip
        if (clip == null || clip.itemCount == 0) { toast("Papan klip kosong"); return }
        val item = clip.getItemAt(0)
        val uri = item.uri
        if (uri != null) { addImageFromUri(uri); return }
        val text = item.coerceToText(this)?.toString()
        if (!text.isNullOrBlank()) canvasView.pasteText(text)
        else toast("Tiada gambar/teks dalam papan klip")
    }

    private fun addImageFromUri(uri: Uri) {
        tvStatus.text = "Memuatkan gambar…"
        Thread {
            val bmp = try { decodeBitmap(uri) } catch (e: Exception) { null }
            runOnUiThread {
                if (bmp == null) { tvStatus.text = "Gambar tidak dapat dibuka"; return@runOnUiThread }
                canvasView.addImage(bmp)
                selectMode(CanvasView.Mode.SELECT)
                tvStatus.text = "Gambar ditampal — seret untuk alih, bulatan di bucu untuk ubah saiz. Pilih ✨ Auto / ✍ untuk tulis di atasnya."
            }
        }.start()
    }

    private fun decodeBitmap(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val rotation = try {
            contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        } catch (_: Exception) { 0 }
        if (rotation == 0) return raw
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }

    // =====================================================================
    // CanvasView.Listener
    // =====================================================================

    override fun onEditText(existing: TextEl?, x: Float, y: Float) {
        val input = EditText(this).apply {
            setText(existing?.text ?: "")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
        }
        val wrap = LinearLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val b = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Tambah teks" else "Betulkan teks")
            .setView(wrap)
            .setPositiveButton("Simpan") { _, _ ->
                canvasView.addOrUpdateText(existing, input.text.toString(), x, y, 40f)
            }
            .setNegativeButton("Batal", null)
        if (existing != null) b.setNeutralButton("Padam") { _, _ -> canvasView.addOrUpdateText(existing, "", x, y, 40f) }
        b.show()
    }

    override fun onStatus(msg: String) { tvStatus.text = msg }

    override fun onDocChanged() { updatePage() }

    // =====================================================================
    private fun confirm(msg: String, yes: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(msg)
            .setPositiveButton("Ya") { _, _ -> yes() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
