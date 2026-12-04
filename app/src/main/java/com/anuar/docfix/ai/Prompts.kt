package com.anuar.docfix.ai

import com.anuar.docfix.doc.DocBlock
import com.anuar.docfix.doc.DocComment
import com.anuar.docfix.doc.DocType
import com.anuar.docfix.doc.LoadedDoc

enum class CheckMode(val title: String) {
    RUJUKAN("BAIKI IKUT KOMEN"),
    QUICK("SEMAKAN PANTAS"),
    AYAT("SEMAK AYAT"),
    AYAT_PERKATAAN("AYAT + PERKATAAN"),
    PENUH("SEMAKAN PENUH")
}

object Prompts {

    fun system(lang: String) = """
Anda ialah editor dokumen profesional, pakar Bahasa Melayu (standard Dewan Bahasa dan Pustaka) dan English.
Tugas anda: menyemak dokumen dan memberi komen pembaikan yang tepat dan boleh terus digunakan.

Jawab HANYA dalam JSON yang sah, tanpa teks lain, dengan format:
{"summary":"rumusan 1-3 ayat tentang kualiti dokumen","comments":[{"blockId":1,"category":"EJAAN","severity":"tinggi","original":"teks asal tepat","suggestion":"teks pembetulan","explanation":"sebab ringkas"}]}

Peraturan:
- "original" MESTI salinan tepat (huruf demi huruf, termasuk tanda baca) sebahagian teks blok tersebut, cukup panjang supaya unik dalam blok itu, kerana ia akan diganti terus.
- "suggestion" ialah teks gantian penuh untuk "original". Untuk komen umum tanpa gantian, letak "original":"" dan "suggestion":"".
- "category" salah satu: EJAAN, PERKATAAN, TATABAHASA, AYAT, TANDA_BACA, GAYA, STRUKTUR, KONSISTENSI, FAKTA, FORMAT, DIAGRAM.
- "severity" salah satu: tinggi, sederhana, rendah.
- Kekalkan bahasa asal setiap blok (jangan terjemah). Tulis "explanation" dan "summary" dalam $lang.
- Jangan ubah nama khas, nombor rujukan, kod, alamat atau istilah teknikal yang betul.
- Jangan ulang komen yang sama. Maksimum 40 komen; utamakan yang paling penting.
""".trim()

    private fun focus(mode: CheckMode, type: DocType): String {
        val base = when (mode) {
            CheckMode.AYAT -> "FOKUS: PEMERIKSAAN AYAT — struktur ayat, ayat tergantung/tidak lengkap, ayat terlalu panjang atau berbelit, tatabahasa, kata hubung, tanda baca, kejelasan maksud dan aliran antara ayat. Beri ayat yang telah diperbaiki sebagai suggestion."
            CheckMode.AYAT_PERKATAAN -> "FOKUS: PEMERIKSAAN AYAT DAN PERKATAAN — semua isu ayat (struktur, tatabahasa, tanda baca, kejelasan) serta ejaan, typo, perkataan salah guna, imbuhan, 'di' sebagai kata sendi vs awalan, kata pinjaman, perkataan berulang, istilah tidak konsisten dan huruf besar/kecil."
            CheckMode.PENUH -> "FOKUS: SEMAKAN PENUH sebagai editor kanan — semua isu ayat dan perkataan, serta struktur dokumen, susunan isi, tajuk, konsistensi format (nombor, tarikh, unit, singkatan), nada profesional, dan maklumat yang bercanggah atau kurang lengkap."
            CheckMode.QUICK, CheckMode.RUJUKAN -> ""
        }
        val extra = when (type) {
            DocType.PPTX -> "\nIni ialah slaid pembentangan: pastikan teks padat, selari (parallel structure) dan sesuai untuk slaid."
            DocType.DIAGRAM_TEXT, DocType.DIAGRAM_IMAGE -> "\nIni ialah diagram: semak juga ejaan label, aliran/logik sambungan, langkah yang hilang, istilah yang tidak konsisten dan kejelasan diagram (category DIAGRAM)."
            else -> ""
        }
        return base + extra
    }

    fun userBlocks(d: LoadedDoc, mode: CheckMode, chunk: List<DocBlock>) = buildString {
        appendLine("Dokumen: ${d.name} (jenis: ${d.type.label})")
        appendLine(focus(mode, d.type))
        appendLine()
        appendLine("Blok teks dokumen (format [#id | label]):")
        chunk.forEach {
            appendLine("[#${it.id} | ${it.label}]")
            appendLine(it.text)
            appendLine()
        }
        append("Pulangkan JSON mengikut format yang ditetapkan. Gunakan blockId daripada [#id].")
    }

    fun chunk(blocks: List<DocBlock>, max: Int = 12000): List<List<DocBlock>> {
        val out = mutableListOf<List<DocBlock>>()
        var cur = mutableListOf<DocBlock>()
        var size = 0
        for (b in blocks) {
            if (size + b.text.length > max && cur.isNotEmpty()) {
                out += cur; cur = mutableListOf(); size = 0
            }
            cur += b; size += b.text.length + 30
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    // ================================================================ BAIKI IKUT DOKUMEN KOMEN
    fun refSystem(lang: String) = """
Anda ialah penulis teknikal kanan yang membetulkan dokumen berdasarkan KOMEN SEMAKAN (contoh: borang Document Review Comment Form daripada IV&V, penyemak atau pelanggan).
Anda diberi:
(A) DOKUMEN KOMEN — senarai perkara yang perlu dibaiki (rujukan).
(B) DOKUMEN SASARAN — blok teks bertanda [#id | label] yang perlu dibaiki.
Tugas: bagi SETIAP komen dalam (A), cari bahagian berkaitan dalam (B) dan hasilkan suntingan teks yang menyelesaikan komen itu.

Jawab HANYA dalam JSON yang sah, tanpa teks lain:
{"summary":"rumusan ringkas","items":[{"ref":"1","comment":"ringkasan komen penyemak","severity":"sederhana","status":"DONE","action":"maklum balas kepada penyemak: apa yang dibuat dan di mana","edits":[{"blockId":12,"original":"teks asal tepat","suggestion":"teks baharu"}]}]}

Peraturan:
- Satu item bagi setiap komen dalam (A), ikut nombor komen asal dalam "ref". Jangan langkau mana-mana komen.
- "original" MESTI salinan tepat (huruf demi huruf, termasuk tanda baca) sebahagian teks blok itu dan unik dalam blok tersebut. "suggestion" ialah teks gantian penuh untuk "original".
- Untuk MENAMBAH kandungan baharu (akronim, istilah glosari, nota, prosedur, perenggan), pilih blok paling sesuai sebagai lokasi, letak "original" = beberapa perkataan terakhir blok itu, dan "suggestion" = perkataan yang sama + "\n\n" + kandungan baharu. "\n\n" menjadi perenggan baharu dalam dokumen. Untuk senarai, gunakan satu "\n\n" bagi setiap baris baharu.
- Jika komen menyebut beberapa lokasi atau angka yang mesti selaras, betulkan SEMUA tempat berkaitan supaya dokumen konsisten.
- Jangan reka fakta, nama orang, nilai yang perlu dipersetujui pihak lain atau hasil ukuran sebenar. Masukkan penanda jelas seperti "[UNTUK DISAHKAN: ...]" (status PARTIALLY UPDATED), atau tiada edit dengan status NO CHANGES dan terangkan sebabnya dalam "action".
- Perubahan format sahaja (italic, merge cells, susun atur jadual, rajah/gambar) tidak boleh dibuat melalui teks: nyatakan tindakan manual yang perlu dibuat dalam "action" dan beri status PARTIALLY UPDATED atau NO CHANGES.
- "status": DONE (selesai sepenuhnya), PARTIALLY UPDATED atau NO CHANGES. "severity": tinggi, sederhana atau rendah (ikut tahap keterukan komen).
- Kekalkan bahasa, gaya, istilah teknikal dan penomboran dokumen asal.
- Label "Hlm N" ialah nombor halaman fizikal fail. Nombor muka surat dalam komen mungkin berbeza (contoh i, ii, atau "1 daripada 27"), jadi cari lokasi berdasarkan kandungan.
- Tulis "comment", "action" dan "summary" dalam $lang.
""".trim()

    const val EXTRACT_COMMENTS = """Dokumen yang dilampirkan/diberi ialah DOKUMEN KOMEN SEMAKAN (contoh: borang Document Review Comment Form).
Senaraikan SETIAP komen dengan lengkap mengikut nombor asal. Salin teks komen sepenuhnya (termasuk sub-perkara i, ii, a, b), bersama lokasi (muka surat, perenggan/seksyen, jadual, rajah) dan kategori/keterukan jika ada.
Jawab HANYA JSON: {"comments":[{"ref":"1","location":"m/s ii, Kawalan Dokumen","text":"teks komen penuh","severity":"3"}]}"""

    fun extractComments(refName: String, refText: String?) = buildString {
        appendLine("Dokumen komen/semakan: \"$refName\"${if (refText == null) " (dilampirkan di atas)" else ""}.")
        if (refText != null) { appendLine(); appendLine(refText); appendLine() }
        appendLine("Senaraikan SEMUA komen / perkara yang perlu dibaiki, ikut nombor asal. Salin teks setiap komen dengan LENGKAP (termasuk sub-perkara i, ii, iii dan cadangan penyemak).")
        appendLine("Abaikan pengepala, hak cipta, sejarah semakan dan jadual penerangan kod kategori/keterukan/status.")
        appendLine("Gunakan format TEKS BIASA ini sahaja (bukan JSON), satu blok bagi setiap komen:")
        appendLine("@@KOMEN 1 | lokasi (muka surat, perenggan, jadual, rajah)")
        appendLine("teks penuh komen")
        appendLine("@@KOMEN 2 | lokasi")
        appendLine("teks penuh komen")
        append("Jangan tulis apa-apa selain blok-blok tersebut.")
    }

    fun refUser(target: LoadedDoc, refName: String, refText: String?, chunk: List<DocBlock>, part: String) = buildString {
        appendLine("(A) DOKUMEN KOMEN: $refName")
        if (refText != null) {
            appendLine(refText)
        } else {
            appendLine("(tiada)")
        }
        appendLine()
        appendLine("(B) DOKUMEN SASARAN: ${target.name} (jenis: ${target.type.label})$part")
        appendLine("Blok teks (format [#id | label]):")
        chunk.forEach {
            appendLine("[#${it.id} | ${it.label}]")
            appendLine(it.text)
            appendLine()
        }
        append("Pulangkan JSON mengikut format yang ditetapkan. Gunakan blockId daripada [#id].")
    }

    fun diagramImage(d: LoadedDoc, mode: CheckMode) = """
Gambar ini ialah diagram/carta alir bernama "${d.name}".
1) Transkripsikan semua label/teks dalam diagram ke medan "transcript" (satu label setiap baris, ikut aliran diagram).
2) Semak diagram tersebut. ${focus(if (mode == CheckMode.QUICK) CheckMode.PENUH else mode, DocType.DIAGRAM_IMAGE)}
Gunakan blockId 0 untuk semua komen. "original" mesti substring tepat daripada "transcript" (atau "" untuk komen umum seperti sambungan yang hilang).
Jawab HANYA JSON: {"transcript":"...","summary":"...","comments":[...]}
""".trim()

    const val TRANSCRIBE = """Transkripsikan SEMUA teks dalam PDF ini dengan tepat, halaman demi halaman, perenggan demi perenggan. Jangan betulkan apa-apa kesilapan. Jawab HANYA JSON: {"pages":[{"page":1,"paragraphs":["perenggan 1","perenggan 2"]}]}"""

    fun mermaid(blocks: List<DocBlock>, comments: List<DocComment>) = buildString {
        appendLine("Berdasarkan diagram (gambar jika dilampirkan) dan teks/label berikut, hasilkan semula diagram yang TELAH DIPERBAIKI dalam sintaks Mermaid (flowchart TD atau jenis yang paling sesuai).")
        appendLine("Betulkan ejaan label, lengkapkan langkah/sambungan yang hilang, dan susun aliran dengan logik.")
        appendLine("Jawab HANYA kod Mermaid, tanpa ``` dan tanpa penerangan.")
        appendLine()
        appendLine("LABEL / TEKS:")
        blocks.forEach { appendLine("- ${it.text}") }
        val useful = comments.filter { it.explanation.isNotBlank() }.take(40)
        if (useful.isNotEmpty()) {
            appendLine()
            appendLine("KOMEN SEMAKAN:")
            useful.forEach { appendLine("- ${it.explanation}${if (it.suggestion.isNotBlank()) " (cadangan: ${it.suggestion})" else ""}") }
        }
    }

    fun findObjects(query: String) = """
Cari objek berikut dalam gambar: "$query".
Pulangkan JSON sahaja: {"objects":[{"label":"nama objek","box":[x_min,y_min,x_max,y_max]}]}
Koordinat dinormalkan 0-1000 relatif kepada lebar (x) dan tinggi (y) gambar. Kotak mesti meliputi seluruh objek termasuk bayangnya.
Jika tiada, pulangkan {"objects":[]}.
""".trim()

    fun ocr(fix: Boolean) = buildString {
        append("Salin SEMUA teks dalam gambar ini dengan tepat (OCR). Kekalkan susunan baris dan perenggan. Untuk jadual, gunakan | sebagai pemisah lajur. ")
        if (fix) append("Betulkan hanya kesilapan ejaan yang jelas berpunca daripada imbasan. ")
        append("Jangan tambah sebarang ulasan atau tajuk — jawab teks sahaja.")
    }
}
