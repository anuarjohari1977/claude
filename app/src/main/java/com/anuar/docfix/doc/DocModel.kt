package com.anuar.docfix.doc

import android.graphics.Bitmap

enum class DocType(val label: String) {
    PDF("PDF"), DOCX("WORD"), PPTX("SLIDES"), TEXT("TEKS"), DIAGRAM_IMAGE("DIAGRAM"), DIAGRAM_TEXT("DIAGRAM")
}

/**
 * Satu blok teks dokumen (perenggan / baris / label slaid).
 * [part] & [index] menunjuk lokasi asal dalam fail supaya boleh ditulis semula.
 */
data class DocBlock(
    val id: Int,
    val label: String,
    val text: String,
    val original: String,
    val part: String = "",
    val index: Int = 0
)

class LoadedDoc(
    val name: String,
    val type: DocType,
    val bytes: ByteArray,
    val mime: String,
    val blocks: List<DocBlock>,
    val previews: List<Bitmap> = emptyList(),
    val needsOcr: Boolean = false
)

enum class CommentStatus { PENDING, ACCEPTED, REJECTED }

data class DocComment(
    val id: Int,
    val blockId: Int,
    val category: String,
    val severity: String,
    val original: String,
    val suggestion: String,
    val explanation: String,
    val source: String = "AI",
    val status: CommentStatus = CommentStatus.PENDING,
    /** Untuk mod "Baiki ikut komen": nombor komen dalam dokumen komen (Skrin 2). */
    val ref: String = "",
    /** Maklum balas / tindakan yang diambil bagi komen tersebut. */
    val action: String = "",
    /** Status cadangan Claude: DONE / PARTIALLY UPDATED / NO CHANGES. */
    val refStatus: String = "",
    /** Teks blok sebelum & selepas pembetulan diterima (untuk screenshot bukti). */
    val beforeText: String = "",
    val afterText: String = ""
)
