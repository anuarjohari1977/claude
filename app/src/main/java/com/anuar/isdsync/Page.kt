package com.anuar.isdsync

import android.content.Context

/** Antara muka hab utama (HTML/JS) - disimpan dalam assets/hub.html. */
object Page {
    fun html(c: Context): String = c.assets.open("hub.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
}
