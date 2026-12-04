package com.anuar.docfix.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.result.contract.ActivityResultContract
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object FileUtil {

    fun readBytes(ctx: Context, uri: Uri): ByteArray =
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw Exception("Tidak dapat membaca fail")

    fun displayName(ctx: Context, uri: Uri): String {
        var name: String? = null
        if (uri.scheme == "content") {
            try {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (i >= 0) name = c.getString(i)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "dokumen"
    }

    fun mime(ctx: Context, uri: Uri): String? = ctx.contentResolver.getType(uri)

    fun write(ctx: Context, uri: Uri, bytes: ByteArray) {
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: throw Exception("Tidak dapat menulis fail")
    }

    /** Baca gambar sebagai bitmap ARGB_8888 boleh-ubah, saiz maksimum [maxDim]. */
    fun decodeBitmap(ctx: Context, uri: Uri, maxDim: Int): Bitmap {
        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(ctx.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                val w = info.size.width
                val h = info.size.height
                val m = max(w, h)
                if (m > maxDim) {
                    val s = maxDim.toFloat() / m
                    decoder.setTargetSize((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1))
                }
            }
        } else {
            decodeBitmapBytes(readBytes(ctx, uri), maxDim)
        }
        return ensureArgb(bmp)
    }

    fun decodeBitmapBytes(bytes: ByteArray, maxDim: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: throw Exception("Tidak dapat membaca gambar")
        return ensureArgb(bmp)
    }

    private fun ensureArgb(b: Bitmap): Bitmap =
        if (b.config != Bitmap.Config.ARGB_8888 || !b.isMutable) b.copy(Bitmap.Config.ARGB_8888, true) else b

    /** Tukar bitmap kepada JPEG base64 (latar putih, saiz maks) untuk dihantar ke Claude. */
    fun bitmapToBase64(src: Bitmap, maxDim: Int = 1568, quality: Int = 88): String {
        val m = max(src.width, src.height)
        val s = if (m > maxDim) maxDim.toFloat() / m else 1f
        val w = (src.width * s).roundToInt().coerceAtLeast(1)
        val h = (src.height * s).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val scaled = if (s != 1f) Bitmap.createScaledBitmap(src, w, h, true) else src
        c.drawBitmap(scaled, 0f, 0f, null)
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, quality, bos)
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    fun shareText(ctx: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, "Kongsi")
        if (ctx !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    }
}

/** Kontrak "Simpan sebagai" — input: (nama fail, jenis MIME). */
class CreateFileContract : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.second)
            .putExtra(Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}
