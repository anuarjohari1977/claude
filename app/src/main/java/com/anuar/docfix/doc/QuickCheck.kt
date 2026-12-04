package com.anuar.docfix.doc

/** Semakan pantas OFFLINE (tanpa AI): ruang berganda, perkataan berulang, tanda baca & ejaan lazim. */
object QuickCheck {

    private val SPELLING = mapOf(
        // Bahasa Melayu (kesilapan lazim)
        "diatas" to "di atas", "didalam" to "di dalam", "dimana" to "di mana", "disini" to "di sini",
        "disitu" to "di situ", "dibawah" to "di bawah", "diluar" to "di luar", "diantara" to "di antara",
        "disamping" to "di samping", "dihadapan" to "di hadapan", "kedalam" to "ke dalam", "keatas" to "ke atas",
        "kebawah" to "ke bawah", "kesana" to "ke sana", "kemana" to "ke mana", "samada" to "sama ada",
        "walaubagaimanapun" to "walau bagaimanapun", "mengenalpasti" to "mengenal pasti",
        "dikenalpasti" to "dikenal pasti", "maklumbalas" to "maklum balas", "sistim" to "sistem",
        "teknoloji" to "teknologi", "analisa" to "analisis", "ambilalih" to "ambil alih",
        "kordinasi" to "koordinasi", "tanggungjawap" to "tanggungjawab", "ianya" to "ia",
        "mempunyai ada" to "mempunyai", "di sebabkan" to "disebabkan", "di laksanakan" to "dilaksanakan",
        "di jalankan" to "dijalankan", "di buat" to "dibuat", "di lakukan" to "dilakukan",
        "praktikaliti" to "kepraktisan", "objektif-objektif" to "objektif",
        // English (common misspellings)
        "recieve" to "receive", "seperate" to "separate", "occured" to "occurred", "definately" to "definitely",
        "accomodate" to "accommodate", "untill" to "until", "wich" to "which", "adress" to "address",
        "enviroment" to "environment", "goverment" to "government", "maintainance" to "maintenance",
        "acheive" to "achieve", "beleive" to "believe", "calender" to "calendar", "existance" to "existence",
        "independant" to "independent", "neccessary" to "necessary", "occurence" to "occurrence",
        "refered" to "referred", "succesful" to "successful", "tommorow" to "tomorrow", "truely" to "truly"
    )

    private val repeated = Regex("\\b(\\p{L}{2,})(\\s+)(\\1)\\b", RegexOption.IGNORE_CASE)
    private val doubleSpace = Regex("(\\S+) {2,}(\\S+)")
    private val spaceBeforePunct = Regex("(\\p{L}+) +([,;:!?.])(?=\\s|$)")
    private val noSpaceAfter = Regex("(\\p{L})([,;])(\\p{L})")
    private val lowerAfterStop = Regex("(\\p{L}{4,}[.!?])(\\s+)(\\p{Ll}\\p{L}*)")
    private val spellRes = SPELLING.map { (w, r) -> Regex("\\b${Regex.escape(w)}\\b", RegexOption.IGNORE_CASE) to r }

    fun run(blocks: List<DocBlock>, nextId: () -> Int, isPdf: Boolean = false): List<DocComment> {
        val out = mutableListOf<DocComment>()
        for (b in blocks) {
            val t = b.text
            var count = 0
            fun add(cat: String, orig: String, sug: String, why: String) {
                if (count >= 25 || orig == sug) return
                count++
                out += DocComment(nextId(), b.id, cat, "rendah", orig, sug, why, source = "PANTAS")
            }
            repeated.findAll(t).forEach { m ->
                // PDF: "DOKUMEN Dokumen" biasanya kesan susun atur (tajuk/pengepala), bukan kesilapan
                if (isPdf && m.groupValues[1] != m.groupValues[3]) return@forEach
                add("PERKATAAN", m.value, m.groupValues[1], "Perkataan berulang: \"${m.groupValues[1]}\".")
            }
            if (!isPdf) doubleSpace.findAll(t).forEach { m ->
                add("FORMAT", m.value, "${m.groupValues[1]} ${m.groupValues[2]}", "Ruang berganda.")
            }
            spaceBeforePunct.findAll(t).forEach { m ->
                add("TANDA_BACA", m.value, m.groupValues[1] + m.groupValues[2], "Tiada ruang sebelum tanda baca.")
            }
            noSpaceAfter.findAll(t).forEach { m ->
                add("TANDA_BACA", m.value, "${m.groupValues[1]}${m.groupValues[2]} ${m.groupValues[3]}", "Perlu ruang selepas tanda baca.")
            }
            lowerAfterStop.findAll(t).forEach { m ->
                val w = m.groupValues[3]
                add("AYAT", m.value, m.groupValues[1] + m.groupValues[2] + w.replaceFirstChar { it.uppercaseChar() },
                    "Ayat baharu dimulakan dengan huruf besar.")
            }
            for ((re, right) in spellRes) {
                re.findAll(t).forEach { m ->
                    val fixed = if (m.value.first().isUpperCase()) right.replaceFirstChar { it.uppercaseChar() } else right
                    add("EJAAN", m.value, fixed, "Ejaan/penulisan standard: \"$fixed\".")
                }
            }
        }
        return out
    }
}
