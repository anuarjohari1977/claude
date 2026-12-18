package com.anuar.isdsync

import android.content.Context

/** Tema app: "glass" (kaca merah - lalai), "dark" (biru gelap) atau "light" (krim lembut). */
object Theme {
    private val ALL = setOf("glass", "dark", "light")
    fun get(c: Context): String = c.getSharedPreferences("app", Context.MODE_PRIVATE).getString("theme", "glass")?.takeIf { it in ALL } ?: "glass"
    fun set(c: Context, t: String) = c.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
        .putString("theme", if (t in ALL) t else "glass").apply()
    fun next(t: String) = when (t) { "glass" -> "dark"; "dark" -> "light"; else -> "glass" }
    fun bg(c: Context): Int = when (get(c)) { "light" -> 0xFFF8F3E8.toInt(); "dark" -> 0xFF0B1220.toInt(); else -> 0xFF161616.toInt() }
}
