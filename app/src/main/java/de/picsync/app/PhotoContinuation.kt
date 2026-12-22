package de.picsync.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Carries the photo on to the bottom of the screen: its lowest part mirrored and strongly blurred, so
 * the colours go on without cutting or stretching the face. Thin right below the photo already,
 * because the phone's own buttons lie underneath and have to stay easy to see.
 */
@SuppressLint("ViewConstructor")
internal class PhotoContinuation(
    context: Context,
    photo: Bitmap,
    private val photoWidth: Int,
    private val photoHeight: Int,
    private val overlap: Int,
    private val fullHeight: Int,
) : View(context) {
    private val colours = blur(sketch(photo))
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val thin = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader = LinearGradient(
            0f, overlap / 2f, 0f, overlap * 1.5f,
            0xFF000000.toInt(), (THIN * 255).roundToInt() shl 24, Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        canvas.drawBitmap(colours, null, RectF(0f, 0f, w, h), smooth)
        canvas.drawRect(0f, 0f, w, h, thin)
        canvas.restoreToCount(layer)
    }

    /** Tiny picture of this area: first the strip that lies behind the photo's edge, then its mirror image. */
    private fun sketch(photo: Bitmap): Bitmap {
        val k = SKETCH_WIDTH.toFloat() / photoWidth
        val out = Bitmap.createBitmap(SKETCH_WIDTH, max(1, (fullHeight * k).roundToInt()), Bitmap.Config.ARGB_8888)
        val scale = max(photoWidth.toFloat() / photo.width, photoHeight.toFloat() / photo.height)
        val cropW = (photoWidth / scale).roundToInt().coerceIn(1, photo.width)
        val cropH = (photoHeight / scale).roundToInt().coerceIn(1, photo.height)
        val left = (photo.width - cropW) / 2
        val top = (photo.height - cropH) / 2
        val shown = Rect(left, top, left + cropW, top + cropH)
        val canvas = Canvas(out)
        val edge = overlap * k
        canvas.drawBitmap(photo, shown, RectF(0f, edge - photoHeight * k, SKETCH_WIDTH.toFloat(), edge), smooth())
        canvas.translate(0f, edge)
        canvas.scale(1f, -1f)
        val depth = (fullHeight - overlap) * k + 1
        // Only the end of the photo: a mirrored face would shimmer through behind the buttons.
        shown.top = shown.bottom - max(1, cropH / 4)
        canvas.drawBitmap(photo, shown, RectF(0f, -depth, SKETCH_WIDTH.toFloat(), 0f), smooth())
        return out
    }

    private fun smooth() = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun blur(b: Bitmap): Bitmap {
        val w = b.width
        val h = b.height
        var p = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        repeat(BLUR_PASSES) {
            p = average(p, w, h, 1, 0)
            p = average(p, w, h, 0, 1)
        }
        return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun average(p: IntArray, w: Int, h: Int, dx: Int, dy: Int) = IntArray(p.size) { i ->
        var r = 0
        var g = 0
        var b = 0
        for (d in -BLUR_RADIUS..BLUR_RADIUS) {
            val x = (i % w + d * dx).coerceIn(0, w - 1)
            val c = p[(i / w + d * dy).coerceIn(0, h - 1) * w + x]
            r += c shr 16 and 255
            g += c shr 8 and 255
            b += c and 255
        }
        val n = 2 * BLUR_RADIUS + 1
        0xFF000000.toInt() or (r / n shl 16) or (g / n shl 8) or (b / n)
    }

    private companion object {
        const val SKETCH_WIDTH = 48
        const val BLUR_RADIUS = 3
        const val BLUR_PASSES = 3
        /** Strength in the area of the buttons, on top of the window's own see-through value. */
        const val THIN = 0.38f
    }
}
