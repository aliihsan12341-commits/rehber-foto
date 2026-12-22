package de.picsync.app

import android.graphics.Bitmap
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Enlarges a photo to screen size with a Lanczos filter and light sharpening. This looks clearly
 * better than the system's bilinear stretching, but never invents detail, so faces stay natural.
 */
object PhotoEnhancer {
    private const val LOBES = 3.0
    private const val SHARPEN = 0.45f

    /** Center-crops [source] to the shape of the target and enlarges it. Returns null if already large enough. */
    fun enhance(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap? {
        val scale = maxOf(targetWidth.toFloat() / source.width, targetHeight.toFloat() / source.height)
        if (scale <= 1f || targetWidth <= 0 || targetHeight <= 0) return null
        val cropW = (targetWidth / scale).roundToInt().coerceIn(1, source.width)
        val cropH = (targetHeight / scale).roundToInt().coerceIn(1, source.height)
        val pixels = IntArray(cropW * cropH)
        source.getPixels(pixels, 0, cropW, (source.width - cropW) / 2, (source.height - cropH) / 2, cropW, cropH)
        val large = sharpen(resize(pixels, cropW, cropH, targetWidth, targetHeight), targetWidth, targetHeight)
        return Bitmap.createBitmap(large, targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    }

    private class Weights(val first: IntArray, val values: Array<FloatArray>)

    private fun weights(from: Int, to: Int): Weights {
        val ratio = from.toDouble() / to
        val stretch = maxOf(1.0, ratio)
        val radius = LOBES * stretch
        val first = IntArray(to)
        val values = Array(to) { i ->
            val center = (i + 0.5) * ratio - 0.5
            val start = ceil(center - radius).toInt()
            val end = floor(center + radius).toInt()
            first[i] = start
            val w = FloatArray(end - start + 1) { k -> lanczos((start + k - center) / stretch).toFloat() }
            val sum = w.sum()
            for (k in w.indices) w[k] /= sum
            w
        }
        return Weights(first, values)
    }

    private fun lanczos(x: Double): Double = when {
        abs(x) < 1e-8 -> 1.0
        abs(x) >= LOBES -> 0.0
        else -> LOBES * sin(PI * x) * sin(PI * x / LOBES) / (PI * PI * x * x)
    }

    fun resize(src: IntArray, w: Int, h: Int, outW: Int, outH: Int): IntArray {
        val horizontal = weights(w, outW)
        val vertical = weights(h, outH)
        val rowSize = outW * 3
        val mid = FloatArray(rowSize * h)
        IntStream.range(0, h).parallel().forEach { y ->
            for (x in 0 until outW) {
                val ws = horizontal.values[x]
                var r = 0f; var g = 0f; var b = 0f
                for (k in ws.indices) {
                    val p = src[y * w + (horizontal.first[x] + k).coerceIn(0, w - 1)]
                    r += ws[k] * (p shr 16 and 0xFF); g += ws[k] * (p shr 8 and 0xFF); b += ws[k] * (p and 0xFF)
                }
                val o = y * rowSize + x * 3
                mid[o] = r; mid[o + 1] = g; mid[o + 2] = b
            }
        }
        val out = IntArray(outW * outH)
        IntStream.range(0, outH).parallel().forEach { y ->
            val ws = vertical.values[y]
            val line = FloatArray(rowSize)
            for (k in ws.indices) {
                val o = (vertical.first[y] + k).coerceIn(0, h - 1) * rowSize
                val f = ws[k]
                for (i in 0 until rowSize) line[i] += f * mid[o + i]
            }
            for (x in 0 until outW) out[y * outW + x] = pack(line[x * 3], line[x * 3 + 1], line[x * 3 + 2])
        }
        return out
    }

    /** Unsharp mask on brightness only, so edges get crisper without colored fringes. */
    fun sharpen(src: IntArray, w: Int, h: Int): IntArray {
        val luma = FloatArray(src.size) {
            val p = src[it]
            0.299f * (p shr 16 and 0xFF) + 0.587f * (p shr 8 and 0xFF) + 0.114f * (p and 0xFF)
        }
        val out = IntArray(src.size)
        IntStream.range(0, h).parallel().forEach { y ->
            for (x in 0 until w) {
                var blur = 0f
                for (dy in -2..2) {
                    val row = (y + dy).coerceIn(0, h - 1) * w
                    for (dx in -2..2) blur += KERNEL[dy + 2] * KERNEL[dx + 2] * luma[row + min(maxOf(x + dx, 0), w - 1)]
                }
                val i = y * w + x
                val diff = luma[i] - blur
                // Leave tiny differences alone: they are mostly JPEG noise.
                val add = if (abs(diff) < 1.5f) 0f else (diff * SHARPEN).coerceIn(-18f, 18f)
                val p = src[i]
                out[i] = pack((p shr 16 and 0xFF) + add, (p shr 8 and 0xFF) + add, (p and 0xFF) + add)
            }
        }
        return out
    }

    private val KERNEL = floatArrayOf(1 / 16f, 4 / 16f, 6 / 16f, 4 / 16f, 1 / 16f)

    private fun pack(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)

    private fun channel(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)
}
