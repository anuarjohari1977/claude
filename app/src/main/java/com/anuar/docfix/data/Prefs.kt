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

    companion object {
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
        val MODELS = listOf(
            "claude-sonnet-5-5" to "Seimbang — disyorkan",
            "claude-opus-5-5" to "Paling bijak, lebih perlahan",
            "claude-haiku-5-5" to "Paling pantas & jimat"
        )
    }
}
