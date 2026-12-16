package com.anuar.isdsync

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Tetapan encrypted (akaun ISD, Box, Claude API). */
object Prefs {
    const val DEFAULT_BOX = "https://box.fhsbatwork.com.my/s/ePDe5kdfxjdkeai"
    const val DEFAULT_MODEL = "claude-sonnet-5-5"

    @Volatile private var p: SharedPreferences? = null

    fun get(c: Context): SharedPreferences {
        p?.let { return it }
        synchronized(this) {
            p?.let { return it }
            val app = c.applicationContext
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            val sp = EncryptedSharedPreferences.create(
                app, "isd_cred", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            p = sp
            return sp
        }
    }
}
