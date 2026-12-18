package com.anuar.inkdoc.core

import android.graphics.PointF
import android.graphics.RectF
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.google.mlkit.vision.digitalink.RecognitionContext
import com.google.mlkit.vision.digitalink.WritingArea

/**
 * On-device handwriting → text using Google ML Kit Digital Ink.
 * The language model (~20 MB) is downloaded once, then works offline.
 */
class HandwritingRecognizer(private val onStatus: (String) -> Unit) {

    private var recognizer: DigitalInkRecognizer? = null
    var ready = false
        private set
    var activeTag = ""
        private set

    fun setLanguage(tag: String, onReady: () -> Unit) {
        ready = false
        try { recognizer?.close() } catch (_: Exception) { }
        recognizer = null

        var usedTag = tag
        var id = identifier(tag)
        if (id == null && tag.startsWith("ms")) { usedTag = "ms"; id = identifier("ms") }
        if (id == null) {
            onStatus("Model '$tag' tiada dalam ML Kit — guna English")
            usedTag = "en-US"
            id = identifier("en-US")
        }
        if (id == null) { onStatus("Pengecaman tulisan tangan tidak tersedia"); return }

        val model = DigitalInkRecognitionModel.builder(id).build()
        val manager = RemoteModelManager.getInstance()
        onStatus("Menyemak model tulisan tangan ($usedTag)…")
        manager.isModelDownloaded(model)
            .addOnSuccessListener { downloaded ->
                if (downloaded == true) {
                    activate(model, usedTag, onReady)
                } else {
                    onStatus("Memuat turun model tulisan tangan ($usedTag)… perlukan internet sekali sahaja")
                    manager.download(model, DownloadConditions.Builder().build())
                        .addOnSuccessListener { activate(model, usedTag, onReady) }
                        .addOnFailureListener { e -> onStatus("Gagal muat turun model: ${e.message}") }
                }
            }
            .addOnFailureListener { e -> onStatus("Ralat model: ${e.message}") }
    }

    private fun identifier(tag: String): DigitalInkRecognitionModelIdentifier? =
        try { DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag) } catch (_: Exception) { null }

    private fun activate(model: DigitalInkRecognitionModel, tag: String, onReady: () -> Unit) {
        recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
        ready = true
        activeTag = tag
        onStatus("✓ Tulisan tangan sedia ($tag) — tulis, berhenti sekejap, ia jadi teks digital")
        onReady()
    }

    /** strokes are in page units; [area] is their bounding box. */
    fun recognize(strokes: List<List<PointF>>, area: RectF, callback: (String?) -> Unit) {
        val r = recognizer
        if (r == null || !ready) { callback(null); return }
        val inkBuilder = Ink.builder()
        var t = 0L
        for (s in strokes) {
            val sb = Ink.Stroke.builder()
            for (p in s) {
                sb.addPoint(Ink.Point.create(p.x - area.left, p.y - area.top, t))
                t += 10
            }
            inkBuilder.addStroke(sb.build())
            t += 150
        }
        val ctx = RecognitionContext.builder()
            .setPreContext("")
            .setWritingArea(WritingArea(maxOf(1f, area.width()), maxOf(1f, area.height())))
            .build()
        r.recognize(inkBuilder.build(), ctx)
            .addOnSuccessListener { result -> callback(result.candidates.firstOrNull()?.text) }
            .addOnFailureListener { callback(null) }
    }

    fun close() {
        try { recognizer?.close() } catch (_: Exception) { }
    }
}
