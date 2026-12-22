package de.picsync.app

import android.graphics.Bitmap
import java.io.File
import kotlin.math.abs

/**
 * Full-size WhatsApp pictures, private to this app. The phone often keeps only a tiny preview of
 * photos that were synced through a Google account, which looks bad on a whole screen.
 */
class PhotoStore(private val dir: File) {

    private fun file(contactId: Long) = File(dir, "$contactId.jpg")

    fun has(contactId: Long) = file(contactId).exists()

    fun save(contactId: Long, jpeg: ByteArray) {
        dir.mkdirs()
        val temp = File(dir, "$contactId.tmp")
        temp.writeBytes(jpeg)
        if (!temp.renameTo(file(contactId))) temp.delete()
    }

    /** Whether [phonePhoto] is still the picture stored here. Null if nothing is stored. */
    fun matches(contactId: Long, phonePhoto: Bitmap): Boolean? {
        val stored = runCatching { decodeScaled(file(contactId).readBytes(), 320) }.getOrNull() ?: return null
        return sameMotif(stored, phonePhoto)
    }

    /**
     * The better picture for the call screen. The stored one is only used if it is larger and shows
     * the same motif as the phone's own photo, so a photo the user picked is never swapped out.
     */
    fun best(contactId: Long, phonePhoto: Bitmap, maxPx: Int): Bitmap {
        val stored = runCatching { file(contactId).takeIf { it.exists() }?.readBytes()?.let { decodeScaled(it, maxPx) } }
            .getOrNull() ?: return phonePhoto
        val larger = minOf(stored.width, stored.height) > minOf(phonePhoto.width, phonePhoto.height)
        return if (larger && sameMotif(stored, phonePhoto)) stored else phonePhoto
    }

    companion object {
        private const val GRID = 12
        private const val MAX_DIFFERENCE = 14.0

        /** Compares tiny versions of both pictures: survives rescaling and recompression, not another picture. */
        fun sameMotif(a: Bitmap, b: Bitmap): Boolean {
            val x = grid(a)
            val y = grid(b)
            return x.indices.sumOf { abs(x[it] - y[it]) } / x.size <= MAX_DIFFERENCE
        }

        /** Average color of each cell in the centered square of the picture. */
        private fun grid(bitmap: Bitmap): DoubleArray {
            val side = minOf(bitmap.width, bitmap.height)
            val pixels = IntArray(side * side)
            bitmap.getPixels(pixels, 0, side, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
            val sums = DoubleArray(GRID * GRID * 3)
            val counts = IntArray(GRID * GRID)
            for (y in 0 until side) for (x in 0 until side) {
                val cell = y * GRID / side * GRID + x * GRID / side
                val p = pixels[y * side + x]
                sums[cell * 3] += (p shr 16 and 0xFF).toDouble()
                sums[cell * 3 + 1] += (p shr 8 and 0xFF).toDouble()
                sums[cell * 3 + 2] += (p and 0xFF).toDouble()
                counts[cell]++
            }
            return DoubleArray(sums.size) { sums[it] / maxOf(counts[it / 3], 1) }
        }
    }
}
