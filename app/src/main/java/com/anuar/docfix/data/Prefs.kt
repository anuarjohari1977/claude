package com.anuar.docfix.data

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("docfix", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var model: String
        get() = sp.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = sp.edit().putString("model", v.trim().ifBlank { DEFAULT_MODEL }).apply()

    var language: String
        get() = sp.getString("lang", "Bahasa Melayu") ?: "Bahasa Melayu"
        set(v) = sp.edit().putString("lang", v).apply()

    /** Nama pengguna untuk sapaan di papan pemuka. */
    var userName: String
        get() = sp.getString("user_name", "Anuar") ?: "Anuar"
        set(v) = sp.edit().putString("user_name", v.trim().ifBlank { "Anuar" }).apply()

    /** Perkataan tambahan dalam kamus pengguna. */
    var customWords: Set<String>
        get() = sp.getStringSet("custom_words", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("custom_words", v).apply()

    /** Storan Box syarikat (pautan kongsi Nextcloud). */
    var boxLink: String
        get() = sp.getString("box_link", DEFAULT_BOX) ?: DEFAULT_BOX
        set(v) = sp.edit().putString("box_link", v.trim()).apply()

    var boxPass: String
        get() = sp.getString("box_pass", "") ?: ""
        set(v) = sp.edit().putString("box_pass", v).apply()

    var boxFolder: String
        get() = sp.getString("box_folder", "DocFix") ?: "DocFix"
        set(v) = sp.edit().putString("box_folder", v.trim().trim('/').ifBlank { "DocFix" }).apply()

    companion object {
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
        const val DEFAULT_BOX = "https://box.fhsbatwork.com.my/s/3ycT34LTJWp8DkY"
        val MODELS = listOf(
            "claude-sonnet-5-5" to "Seimbang — disyorkan",
            "claude-opus-5-5" to "Paling bijak, lebih perlahan",
            "claude-haiku-5-5" to "Paling pantas & jimat"
        )
    }
}
