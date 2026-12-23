package de.picsync.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread
import kotlin.math.min

/** The other person in a call. */
class Caller(val name: String, val number: String, val photo: Bitmap)

internal const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
internal const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT

internal fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

internal fun label(context: Context, value: String, size: Float, bold: Boolean = false) = TextView(context).apply {
    text = value
    textSize = size
    setTextColor(Color.WHITE)
    gravity = Gravity.CENTER_HORIZONTAL
    maxLines = 2
    ellipsize = TextUtils.TruncateAt.END
    setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
    if (bold) setTypeface(typeface, Typeface.BOLD)
}

/** Height of the photo's lower edge that fades out into what lies below. */
internal const val FADE_DP = 56

/** Photo with the name on top. The lower edge fades out into the phone's own call screen. */
@SuppressLint("ViewConstructor")
internal class CallPhotoView(
    context: Context,
    caller: Caller,
    private val heightPx: Int,
    private val small: Boolean = false,
) : FrameLayout(context) {
    private val eraser = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    init {
        val picture = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(caller.photo)
        }
        addView(picture, LayoutParams(MATCH, MATCH))
        improve(picture, caller.photo)
        // Keeps the name readable on bright photos.
        val shade = View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB3000000.toInt(), Color.TRANSPARENT))
        }
        addView(shade, LayoutParams(MATCH, dp(if (small) 64 else 200), Gravity.TOP))
        if (small) addSmallName(caller.name) else addHeader(caller)
    }

    /** In the corner, so that it does not lie across the face. */
    private fun addSmallName(name: String) {
        val view = label(context, name, 20f, bold = true).apply {
            maxLines = 1
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        addView(view, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
    }

    private fun addHeader(caller: Caller) {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(48), dp(56), 0)
            addView(label(context, caller.number, 16f), MATCH, WRAP)
            addView(label(context, caller.name, 36f, bold = true), MATCH, WRAP)
        }
        addView(header, LayoutParams(MATCH, WRAP, Gravity.TOP))
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        // The phone's own name would shimmer through a soft edge of the small photo.
        val fade = dp(if (small) 8 else FADE_DP).toFloat()
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        super.dispatchDraw(canvas)
        eraser.shader = LinearGradient(0f, h, 0f, h - fade, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, h - fade, w, h, eraser)
        canvas.restoreToCount(layer)
    }

    /** Swaps in a better enlarged copy as soon as it is ready; the original is shown until then. */
    private fun improve(view: ImageView, photo: Bitmap) {
        val screen = resources.displayMetrics.widthPixels
        val width = min(screen, MAX_WIDTH_PX)
        val height = (width.toLong() * heightPx / screen).toInt()
        thread(name = "photo-enhance") {
            val better = try {
                PhotoEnhancer.enhance(photo, width, height)
            } catch (e: OutOfMemoryError) {
                null
            } ?: return@thread
            Handler(Looper.getMainLooper()).post { view.setImageBitmap(better) }
        }
    }

    private companion object {
        const val MAX_WIDTH_PX = 1440
    }
}
