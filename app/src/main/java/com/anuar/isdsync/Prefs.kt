package com.anuar.isdsync

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

/** Muat naik fail ke link kongsi Box (Nextcloud/ownCloud public share). */
object Box {
    fun upload(c: Context, name: String, bytes: ByteArray, mime: String = "application/octet-stream"): String {
        val prefs = Prefs.get(c)
        val link = prefs.getString("box", Prefs.DEFAULT_BOX)?.ifBlank { Prefs.DEFAULT_BOX } ?: Prefs.DEFAULT_BOX
        val uri = Uri.parse(link)
        val seg = uri.pathSegments
        val token = seg.getOrNull(seg.indexOf("s") + 1) ?: return "link Box tak sah"
        val base = "${uri.scheme}://${uri.host}" + (if (uri.port > 0) ":${uri.port}" else "")
        val pw = prefs.getString("boxpw", "") ?: ""
        val file = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val tries = listOf(
            "$base/public.php/webdav/$file" to "$token:$pw",
            "$base/public.php/dav/files/$token/$file" to (if (pw.isNotEmpty()) "anonymous:$pw" else null)
        )
        var last = "ralat"
        for ((url, cred) in tries) {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "PUT"; conn.doOutput = true
                conn.connectTimeout = 15000; conn.readTimeout = 60000
                conn.setRequestProperty("Content-Type", mime)
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                if (cred != null) conn.setRequestProperty("Authorization",
                    "Basic " + Base64.encodeToString(cred.toByteArray(), Base64.NO_WRAP))
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode; conn.disconnect()
                if (code in 200..299) return "OK"
                last = "HTTP $code"
            } catch (e: Exception) { last = e.message ?: "ralat" }
        }
        return last
    }
}
