package com.anuar.isdsync

import android.content.Context

/** Tema app: "dark" (asal) atau "light" (krim lembut). */
object Theme {
    fun get(c: Context): String = c.getSharedPreferences("app", Context.MODE_PRIVATE).getString("theme", "dark") ?: "dark"
    fun set(c: Context, t: String) = c.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
        .putString("theme", if (t == "light") "light" else "dark").apply()
}
