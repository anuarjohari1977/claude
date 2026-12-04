package com.anuar.docfix.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Kawasan topeng (mask) untuk dibuang: lorekan jari atau kotak dari AI. Koordinat dalam piksel gambar. */
sealed class MaskItem {
    data class MaskStroke(val points: List<Offset>, val width: Float) : MaskItem()
    data class MaskBox(val rect: Rect, val label: String) : MaskItem()
}

object ImageTools {

    /** Buang objek: isi semula kawasan bertopeng menggunakan OpenCV inpainting (Telea). */
    fun inpaint(src: Bitmap, items: List<MaskItem>): Bitmap {
        val rgba = Mat()
        Utils.bitmapToMat(src, rgba)
        val rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val mask = Mat.zeros(rgb.rows(), rgb.cols(), CvType.CV_8UC1)
        val white = Scalar(255.0)
        for (item in items) when (item) {
            is MaskItem.MaskStroke -> {
                val t = max(1, item.width.roundToInt())
                if (item.points.size == 1) {
                    Imgproc.circle(mask, pt(item.points[0]), max(1, t / 2), white, -1)
                } else {
                    item.points.zipWithNext { a, b -> Imgproc.line(mask, pt(a), pt(b), white, t) }
                }
            }
            is MaskItem.MaskBox -> Imgproc.rectangle(
                mask, Point(item.rect.left.toDouble(), item.rect.top.toDouble()),
                Point(item.rect.right.toDouble(), item.rect.bottom.toDouble()), white, -1
            )
        }
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
        Imgproc.dilate(mask, mask, k)
        val radius = max(3.0, min(src.width, src.height) / 120.0)
        val out = Mat()
        Photo.inpaint(rgb, mask, out, radius, Photo.INPAINT_TELEA)
        val outRgba = Mat()
        Imgproc.cvtColor(out, outRgba, Imgproc.COLOR_RGB2RGBA)
        val bmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, bmp)
        listOf(rgba, rgb, mask, k, out, outRgba).forEach { it.release() }
        return bmp
    }

    private fun pt(o: Offset) = Point(o.x.toDouble(), o.y.toDouble())

    fun rotate(src: Bitmap, deg: Float): Bitmap {
        val m = Matrix().apply { postRotate(deg) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    fun flipH(src: Bitmap): Bitmap {
        val m = Matrix().apply { postScale(-1f, 1f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /** brightness: -100..100, contrast: 0.5..2, saturation: 0..2 */
    fun colorMatrix(brightness: Float, contrast: Float, saturation: Float): ColorMatrix {
        val cm = ColorMatrix()
        cm.setSaturation(saturation)
        val t = (1f - contrast) * 128f + brightness
        val c = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(c)
        return cm
    }

    fun applyMatrix(src: Bitmap, cm: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
        return out
    }

    fun sharpen(src: Bitmap): Bitmap {
        val m = Mat()
        Utils.bitmapToMat(src, m)
        val kernel = Mat(3, 3, CvType.CV_32F)
        kernel.put(0, 0, 0.0, -1.0, 0.0, -1.0, 5.0, -1.0, 0.0, -1.0, 0.0)
        val out = Mat()
        Imgproc.filter2D(m, out, -1, kernel)
        val bmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(out, bmp)
        listOf(m, kernel, out).forEach { it.release() }
        return bmp
    }

    /** Mod "imbas dokumen": hitam-putih bersih untuk gambar kertas (bagus sebelum OCR). */
    fun documentScan(src: Bitmap): Bitmap {
        val m = Mat()
        Utils.bitmapToMat(src, m)
        val gray = Mat()
        Imgproc.cvtColor(m, gray, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(gray, gray, Size(3.0, 3.0), 0.0)
        val bin = Mat()
        Imgproc.adaptiveThreshold(gray, bin, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 31, 12.0)
        val outRgba = Mat()
        Imgproc.cvtColor(bin, outRgba, Imgproc.COLOR_GRAY2RGBA)
        val bmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, bmp)
        listOf(m, gray, bin, outRgba).forEach { it.release() }
        return bmp
    }
}
