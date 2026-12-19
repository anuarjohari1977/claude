package com.anuar.docfix.doc

import android.content.Context
import java.util.zip.GZIPInputStream

/**
 * Kamus offline Bahasa Melayu (~66 ribu perkataan, termasuk bentuk berimbuhan)
 * dan English (~274 ribu perkataan). Fail dalam assets/dict.
 */
class Kamus private constructor(private val ms: HashSet<String>, private val en: HashSet<String>) {

    companion object {
        @Volatile
        private var instance: Kamus? = null

        fun get(ctx: Context): Kamus = instance ?: synchronized(this) {
            instance ?: Kamus(load(ctx, "dict/ms.txt.gz"), load(ctx, "dict/en.txt.gz")).also { instance = it }
        }

        private fun load(ctx: Context, path: String): HashSet<String> {
            val set = HashSet<String>(300_000)
            ctx.assets.open(path).use { raw ->
                GZIPInputStream(raw).bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { if (it.isNotBlank()) set += it.trim() }
                }
            }
            return set
        }

        private val PREFIX = listOf(
            "memper", "diper", "menge", "meng", "meny", "mem", "men", "me",
            "penge", "peng", "peny", "pem", "pen", "pe", "per",
            "ber", "be", "ter", "te", "di", "ke", "se"
        )
        private val SUFFIX = listOf("kannya", "annya", "inya", "kan", "an", "i", "nya", "lah", "kah", "pun", "tah")
        private const val ALPHA = "abcdefghijklmnopqrstuvwxyz"

        /** Padanan kata pinjaman BM ↔ English (cth. eskalasi ↔ escalation). */
        private val LOAN = listOf(
            "isasi" to "ization", "isasi" to "isation", "isasi" to "ize", "asi" to "ation", "asi" to "ate",
            "iti" to "ity", "tik" to "tic", "if" to "ive", "si" to "sion", "si" to "tion",
            "is" to "ist", "ik" to "ic", "isme" to "ism", "al" to "al"
        )

        /** Istilah teknikal lazim dalam dokumen IT/kejuruteraan. */
        private val BUILTIN = setOf(
            "failover", "failback", "runbook", "backup", "server", "ransomware", "firmware", "software", "hardware",
            "dashboard", "login", "logout", "email", "online", "offline", "website", "database", "cloud", "storage",
            "telemetri", "rtu", "gsm", "ftp", "sftp", "vpn", "api", "dns", "ttl", "rto", "rpo", "drc", "drp", "bia",
            "uptime", "downtime", "snapshot", "deploy", "deployment", "cluster", "kubernetes", "upload", "download"
        )
    }

    /** Perkataan tambahan pengguna (butang TAMBAH KE KAMUS). */
    @Volatile
    var custom: Set<String> = emptySet()

    val size get() = ms.size + en.size

    fun known(word: String): Boolean {
        val w = word.lowercase()
        if (w in ms || w in en || w in BUILTIN || w in custom) return true
        if (w.contains('-')) {
            val parts = w.split('-').filter { it.isNotEmpty() }
            if (parts.isNotEmpty() && parts.all { knownSimple(it) }) return true
        }
        return knownSimple(w)
    }

    private fun knownSimple(w: String): Boolean {
        if (w in ms || w in en) return true
        // English: bentuk jamak / kata kerja
        for (s in listOf("s", "es", "ed", "d", "ing", "ly", "er", "ers", "'s")) {
            if (w.length > s.length + 2 && w.endsWith(s)) {
                val b = w.dropLast(s.length)
                if (b in en || (b + "e") in en) return true
            }
        }
        // Bahasa Melayu: buang imbuhan dan semak kata dasar, kata pinjaman & kata majmuk
        val roots = malayRoots(w).filter { it.length >= 3 }
        return roots.any { it in ms || it in custom } || roots.any { loan(it) } || roots.any { compound(it) }
    }

    private fun loan(w: String): Boolean {
        val variants = setOf(w, w.replace("k", "c"), w.replace("ks", "x"), w.replace("k", "c").replace("f", "ph"))
        for (v in variants) {
            if (v in en) return true
            for ((m, e) in LOAN) if (v.length > m.length + 2 && v.endsWith(m) && (v.dropLast(m.length) + e) in en) return true
        }
        return false
    }

    private fun compound(w: String): Boolean {
        if (w.length < 9) return false
        for (i in 4 until w.length - 3) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            if ((a in ms && b in ms) || (a in en && b in en)) return true
        }
        return false
    }

    /** Calon kata dasar selepas membuang awalan/akhiran lazim (termasuk peluluhan meN-/peN-). */
    private fun malayRoots(w: String): Set<String> {
        val out = HashSet<String>()
        val bases = mutableListOf(w)
        for (s in SUFFIX) if (w.length > s.length + 2 && w.endsWith(s)) bases += w.dropLast(s.length)
        for (b in bases) {
            out += b
            for (p in PREFIX) {
                if (b.length > p.length + 2 && b.startsWith(p)) {
                    val r = b.drop(p.length)
                    out += r
                    when (p) {
                        "meny", "peny" -> out += "s$r"
                        "mem", "pem" -> out += "p$r"
                        "men", "pen" -> out += "t$r"
                        "meng", "peng" -> out += "k$r"
                    }
                    // apitan ke-...-an / pe-...-an / per-...-an sudah diliputi oleh SUFFIX + PREFIX
                }
            }
        }
        return out
    }

    /** Cadangan pembetulan (jarak edit 1, kemudian 2 terhad) — utamakan BM, kemudian EN. */
    fun suggest(word: String, deep: Boolean = true): String? {
        val w = word.lowercase()
        if (w.length < 3 || w.length > 30) return null
        val e1 = edits(w)
        e1.firstOrNull { it in ms }?.let { return matchCase(word, it) }
        e1.firstOrNull { it in en }?.let { return matchCase(word, it) }
        if (deep && w.length in 5..12) {
            for (c in e1) for (c2 in edits(c)) if (c2 in ms) return matchCase(word, c2)
        }
        return null
    }

    private fun edits(w: String): List<String> {
        val out = LinkedHashSet<String>()
        for (i in 0..w.length) {
            if (i < w.length) out += w.removeRange(i, i + 1)                         // buang
            if (i < w.length - 1) out += w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2) // tukar tempat
            for (c in ALPHA) {
                if (i < w.length) out += w.substring(0, i) + c + w.substring(i + 1) // ganti
                out += w.substring(0, i) + c + w.substring(i)                        // sisip
            }
        }
        out.remove(w)
        return out.toList()
    }

    private fun matchCase(src: String, s: String): String =
        if (src.firstOrNull()?.isUpperCase() == true) s.replaceFirstChar { it.uppercaseChar() } else s
}
