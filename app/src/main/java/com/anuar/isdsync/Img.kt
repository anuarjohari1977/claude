package com.anuar.isdsync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/** Kecilkan gambar (maks 1600px, JPEG 75%) — pulangkan bait asal jika tidak menjimatkan. */
object Img {
    fun shrink(b: ByteArray, max: Int = 1600, q: Int = 75): ByteArray {
        if (b.size < 250_000) return b
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, o)
            if (o.outWidth <= 0) return b
            var ss = 1; while (maxOf(o.outWidth, o.outHeight) / ss > max * 2) ss *= 2
            val bm = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = ss }) ?: return b
            val k = max.toFloat() / maxOf(bm.width, bm.height)
            val sb = if (k < 1f) Bitmap.createScaledBitmap(bm, (bm.width * k).toInt().coerceAtLeast(1), (bm.height * k).toInt().coerceAtLeast(1), true) else bm
            val out = ByteArrayOutputStream(); sb.compress(Bitmap.CompressFormat.JPEG, q, out)
            val r = out.toByteArray()
            if (r.size < b.size * 0.9) r else b
        } catch (_: Throwable) { b }
    }
}
