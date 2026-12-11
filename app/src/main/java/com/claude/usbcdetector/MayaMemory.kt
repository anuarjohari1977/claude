package com.claude.usbcdetector

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Maya's long-term memory: short facts about the user, kept as a Markdown file
 * ("maya-memory.md") in a Nextcloud/ownCloud share so it survives app restarts and reinstalls.
 */
class MayaMemory(private val link: () -> String, private val password: () -> String) {

    companion object {
        const val FILE = "maya-memory.md"
        const val DEFAULT_LINK = "https://box.fhsbatwork.com.my/s/KxPexRxD92FR2LL"
        private const val MAX_FACTS = 200
        private val MARK = Regex("\\[\\[(INGAT|LUPA):\\s*([^\\]]+?)\\s*\\]\\]")
        private val PARTIAL = Regex("\\[\\[[^\\]]*$")

        /** Text to show: memory markers removed (also a half-written one at the end while streaming). */
        fun visible(text: String): String = text.replace(MARK, "").replace(PARTIAL, "").trimEnd()
    }

    private val facts = ArrayList<String>()
    @Volatile var loaded = false; private set
    @Volatile var status = "memory: loading…"; private set

    val size: Int get() = synchronized(facts) { facts.size }
    fun all(): List<String> = synchronized(facts) { ArrayList(facts) }

    /** Downloads the memory file (blocking). */
    fun load() {
        try {
            val box = BoxClient(link(), password())
            box.list() // also checks the link
            val text = try { String(box.download(FILE), Charsets.UTF_8) } catch (e: Exception) {
                if (e.message?.contains("404") == true) "" else throw e
            }
            synchronized(facts) {
                facts.clear()
                text.lines().map { it.trim() }.filter { it.startsWith("- ") }.map { it.removePrefix("- ").trim() }
                    .filter { it.isNotEmpty() }.distinct().take(MAX_FACTS).forEach { facts += it }
            }
            loaded = true
            status = "memory: ${facts.size} saved"
        } catch (e: Exception) {
            status = "memory offline (${e.message?.take(60)})"
        }
    }

    /** Uploads the memory file (blocking). Returns null or an error message. */
    fun save(): String? = try {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val body = buildString {
            append("# Maya – memory for Abang\n\n")
            append("_Updated $now by Anuar-TUNNEL. One fact per line starting with \"- \"; you can edit this file._\n\n")
            all().forEach { append("- ").append(it).append('\n') }
        }
        BoxClient(link(), password()).upload(FILE, body.toByteArray(Charsets.UTF_8))
        status = "memory: ${size} saved"
        null
    } catch (e: Exception) {
        status = "memory not saved (${e.message?.take(60)})"
        e.message ?: "upload failed"
    }

    /** Applies [[INGAT: …]] / [[LUPA: …]] markers from Maya's reply. Returns the changes made. */
    fun apply(reply: String): List<String> {
        val changes = ArrayList<String>()
        synchronized(facts) {
            for (m in MARK.findAll(reply)) {
                val kind = m.groupValues[1]
                val fact = m.groupValues[2].trim().take(300)
                if (fact.isEmpty()) continue
                if (kind == "INGAT") {
                    if (facts.none { it.equals(fact, true) }) { facts += fact; changes += "🧠 Diingat: $fact" }
                } else {
                    val removed = facts.removeAll { it.contains(fact, true) || fact.contains(it, true) }
                    if (removed) changes += "🧠 Dilupakan: $fact"
                }
            }
            while (facts.size > MAX_FACTS) facts.removeAt(0)
        }
        return changes
    }

    fun replaceAll(newFacts: List<String>) {
        synchronized(facts) { facts.clear(); facts.addAll(newFacts.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_FACTS)) }
    }

    /** Section for Maya's system prompt. */
    fun promptSection(): String {
        val list = all()
        return buildString {
            append("\n\nLong-term memory (saved in Abang's box, survives app restarts):\n")
            if (list.isEmpty()) append("(nothing saved yet)\n") else list.forEach { append("- ").append(it).append('\n') }
            append("When Abang tells you something lasting that is worth remembering (his preferences, people, servers and their roles, projects, decisions), ")
            append("add at the very end of your reply one line per fact in exactly this form: [[INGAT: short fact]]. ")
            append("If he asks you to forget something, add [[LUPA: the fact]]. Never store passwords, private keys or API keys. ")
            append("Don't repeat facts that are already in memory. These markers are hidden from the screen.")
        }
    }
}
