package com.anuar.docfix.ui.image

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anuar.docfix.ai.Prompts
import com.anuar.docfix.data.ClaudeClient
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.image.ImageTools
import com.anuar.docfix.image.MaskItem
import com.anuar.docfix.image.OcrEngine
import com.anuar.docfix.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

enum class ImageTab { REMOVE, EDIT, OCR }

class ImageViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val ctx get() = getApplication<Application>()

    var bitmap by mutableStateOf<Bitmap?>(null)

        private set
    private var original: Bitmap? = null
    private val history = ArrayDeque<Bitmap>()
    var canUndo by mutableStateOf(false)
        private set
    var name = "gambar"
        private set

    val mask = mutableStateListOf<MaskItem>()
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var ocrText by mutableStateOf("")

    var brightness by mutableFloatStateOf(0f)
    var contrast by mutableFloatStateOf(1f)
    var saturation by mutableFloatStateOf(1f)
    val adjusting get() = brightness != 0f || contrast != 1f || saturation != 1f

    fun load(uri: Uri) {
        viewModelScope.launch {
            busy = "Memuatkan gambar…"
            try {
                val b = withContext(Dispatchers.IO) { FileUtil.decodeBitmap(ctx, uri, 3000) }
                name = FileUtil.displayName(ctx, uri).substringBeforeLast('.')
                original = b
                history.clear(); canUndo = false
                bitmap = b
                mask.clear(); ocrText = ""; resetAdjust()
            } catch (e: Exception) {
                message = "Gagal buka gambar: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    private fun push(newBmp: Bitmap) {
        bitmap?.let { history.addLast(it); if (history.size > 8) history.removeFirst() }
        canUndo = history.isNotEmpty()
        bitmap = newBmp
    }

    fun undo() {
        val prev = history.removeLastOrNull() ?: return
        bitmap = prev
        canUndo = history.isNotEmpty()
        mask.clear()
    }

    fun resetOriginal() {
        original?.let { if (it !== bitmap) push(it) }
        mask.clear()
    }

    private fun process(label: String, op: (Bitmap) -> Bitmap) {
        val src = bitmap ?: return
        viewModelScope.launch {
            busy = label
            try {
                val out = withContext(Dispatchers.Default) { op(src) }
                push(out)
            } catch (e: Throwable) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    // ---------------- EDIT ----------------
    fun rotate() = process("Memutar…") { ImageTools.rotate(it, 90f) }
    fun flip() = process("Membalikkan…") { ImageTools.flipH(it) }
    fun grayscale() = process("Hitam putih…") { ImageTools.applyMatrix(it, ImageTools.colorMatrix(0f, 1f, 0f)) }
    fun sharpen() = process("Menajamkan…") { ImageTools.sharpen(it) }
    fun scanDoc() = process("Mod imbas dokumen…") { ImageTools.documentScan(it) }

    fun applyAdjust() {
        val cm = ImageTools.colorMatrix(brightness, contrast, saturation)
        process("Menggunakan pelarasan…") { ImageTools.applyMatrix(it, cm) }
        resetAdjust()
    }

    fun resetAdjust() { brightness = 0f; contrast = 1f; saturation = 1f }

    // ---------------- BUANG OBJEK ----------------
    fun addStroke(s: MaskItem.MaskStroke) { mask.add(s) }
    fun clearMask() = mask.clear()
    fun undoMask() { if (mask.isNotEmpty()) mask.removeAt(mask.lastIndex) }

    fun inpaint() {
        if (mask.isEmpty()) { message = "Lorek kawasan yang hendak dibuang dahulu."; return }
        val items = mask.toList()
        mask.clear()
        process("Membuang objek…") { ImageTools.inpaint(it, items) }
    }

    fun aiFind(query: String) {
        val src = bitmap ?: return
        if (query.isBlank()) { message = "Taip objek yang hendak dibuang (cth: orang, tulisan, logo)."; return }
        val key = prefs.apiKey
        if (key.isBlank()) { message = "Sila masukkan Claude API key di Tetapan."; return }
        viewModelScope.launch {
            busy = "Claude sedang mencari \"$query\"…"
            try {
                val b64 = withContext(Dispatchers.Default) { FileUtil.bitmapToBase64(src, 1568, 88) }
                val raw = ClaudeClient(key, prefs.model).send(
                    "Anda pakar penglihatan komputer. Jawab JSON sahaja.",
                    JSONArray().put(ClaudeClient.image(b64)).put(ClaudeClient.text(Prompts.findObjects(query))),
                    1500
                )
                val json = ClaudeClient.parseJsonLenient(raw) as? JSONObject ?: throw Exception("Jawapan tidak sah")
                val arr = json.optJSONArray("objects") ?: JSONArray()
                val w = src.width.toFloat()
                val h = src.height.toFloat()
                var n = 0
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val box = o.optJSONArray("box") ?: continue
                    if (box.length() < 4) continue
                    val l = (box.optDouble(0) / 1000.0 * w).toFloat()
                    val t = (box.optDouble(1) / 1000.0 * h).toFloat()
                    val r = (box.optDouble(2) / 1000.0 * w).toFloat()
                    val b = (box.optDouble(3) / 1000.0 * h).toFloat()
                    if (r <= l || b <= t) continue
                    val px = (r - l) * 0.06f + 4f
                    val py = (b - t) * 0.06f + 4f
                    mask.add(
                        MaskItem.MaskBox(
                            Rect((l - px).coerceAtLeast(0f), (t - py).coerceAtLeast(0f), (r + px).coerceAtMost(w), (b + py).coerceAtMost(h)),
                            o.optString("label")
                        )
                    )
                    n++
                }
                message = if (n == 0) "Claude tidak menjumpai \"$query\"." else "Ditemui $n kawasan. Semak kawasan merah, kemudian tekan BUANG."
            } catch (e: Exception) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    // ---------------- OCR ----------------
    fun ocrLocal() {
        val src = bitmap ?: return
        viewModelScope.launch {
            busy = "OCR pantas (dalam telefon)…"
            try {
                ocrText = OcrEngine.recognize(src)
                if (ocrText.isBlank()) message = "Tiada teks dikesan. Cuba OCR AI."
            } catch (e: Exception) {
                message = "Ralat OCR: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    fun ocrAi(fix: Boolean) {
        val src = bitmap ?: return
        val key = prefs.apiKey
        if (key.isBlank()) { message = "Sila masukkan Claude API key di Tetapan."; return }
        viewModelScope.launch {
            busy = "Claude sedang membaca tulisan dalam gambar…"
            try {
                val b64 = withContext(Dispatchers.Default) { FileUtil.bitmapToBase64(src, 1568, 92) }
                ocrText = ClaudeClient(key, prefs.model).send(
                    "Anda enjin OCR yang sangat tepat.",
                    JSONArray().put(ClaudeClient.image(b64)).put(ClaudeClient.text(Prompts.ocr(fix))),
                    8000
                ).trim()
            } catch (e: Exception) {
                message = "Ralat: ${e.message}"
            } finally {
                busy = null
            }
        }
    }

    suspend fun exportPng(): ByteArray {
        val b = bitmap ?: throw Exception("Tiada gambar")
        return withContext(Dispatchers.Default) {
            ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }
}
