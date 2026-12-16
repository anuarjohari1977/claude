package com.anuar.isdsync

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import java.io.File

/** Simpan punca app tertutup supaya boleh dilihat pada pembukaan seterusnya. */
object CrashLog {
    private fun f(c: Context) = File(c.filesDir, "crash.txt")

    fun install(c: Context) {
        val app = c.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                f(app).writeText("v${BuildConfig.VERSION_NAME}\n" + android.util.Log.getStackTraceString(e).take(4000))
            } catch (_: Exception) {}
            prev?.uncaughtException(t, e)
        }
    }

    fun showIfAny(a: Activity) {
        val file = f(a)
        if (!file.exists()) return
        val txt = file.readText(); file.delete()
        AlertDialog.Builder(a)
            .setTitle("App tertutup sebelum ini")
            .setMessage(txt.take(1500))
            .setPositiveButton("OK", null)
            .setNeutralButton("Salin") { _, _ ->
                (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("crash", txt))
            }.show()
    }
}
