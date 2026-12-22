package de.picsync.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.min

class Caller(val name: String, val number: String, val photo: Bitmap)

/** Full-screen caller photo above the phone app. Plain views, as there is no activity behind it. */
class CallOverlay(
    private val context: Context,
    private val caller: Caller,
    private val isPreview: Boolean,
    private val outgoing: Boolean = false,
    private val onClosed: () -> Unit = {},
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var root: View? = null
    private var done = false

    fun show(): Boolean {
        val view = buildView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            @Suppress("DEPRECATION")
            // Not focusable: volume and power keys keep silencing the ringtone as usual.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return try {
            windows.addView(view, params)
            root = view
            true
        } catch (e: RuntimeException) {
            Log.w("PicSync", "cannot show call photo", e)
            false
        }
    }

    fun dismiss() {
        root?.let { runCatching { windows.removeViewImmediate(it) } }
        root = null
    }

    private fun close() {
        dismiss()
        onClosed()
    }

    // On any failure the overlay still closes, so the phone's own buttons are reachable.
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun answer() {
        if (done) return
        done = true
        if (!isPreview) {
            runCatching { context.getSystemService(TelecomManager::class.java).acceptRingingCall() }
                .onFailure { Log.w("PicSync", "answer failed", it) }
        }
        close()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun reject() {
        if (done) return
        done = true
        if (!isPreview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { context.getSystemService(TelecomManager::class.java).endCall() }
                .onFailure { Log.w("PicSync", "reject failed", it) }
        }
        close()
    }

    /** Declines and sends [text]; an empty text opens the messaging app to write one. */
    private fun rejectWithMessage(text: String) {
        if (done) return
        if (isPreview) {
            Toast.makeText(context, "Örnek görünüm: mesaj gönderilmedi", Toast.LENGTH_SHORT).show()
        } else {
            // Before the overlay goes away: a visible window is what allows opening the messaging app.
            QuickReply.reply(context, caller.number, text)
        }
        reject()
    }

    /** Swaps in a better enlarged copy as soon as it is ready; the original is shown until then. */
    private fun improvePhoto(photo: ImageView, fill: Boolean) {
        val screen = context.resources.displayMetrics
        val width = min(screen.widthPixels, MAX_WIDTH_PX)
        val height = if (fill) (width.toLong() * screen.heightPixels / screen.widthPixels).toInt() else width * caller.photo.height / caller.photo.width
        thread(name = "photo-enhance") {
            val better = try {
                PhotoEnhancer.enhance(caller.photo, width, height)
            } catch (e: OutOfMemoryError) {
                null
            } ?: return@thread
            main.post { if (root != null) photo.setImageBitmap(better) }
        }
    }

    internal fun buildView(): View {
        val fill = CallPhoto.isFill(context)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
        }
        val match = FrameLayout.LayoutParams.MATCH_PARENT
        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT

        if (!fill) {
            // WhatsApp pictures are square. Stretching one over a tall screen looks soft, so keep it
            // sharp at full width and let a blurred copy fill the rest.
            val backdrop = image(blurSource(caller.photo), ImageView.ScaleType.CENTER_CROP).apply {
                alpha = 0.75f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRenderEffect(RenderEffect.createBlurEffect(60f, 60f, Shader.TileMode.CLAMP))
                }
            }
            frame.addView(backdrop, FrameLayout.LayoutParams(match, match))
        }
        val photo = if (fill) {
            image(caller.photo, ImageView.ScaleType.CENTER_CROP)
        } else {
            SoftEdgeImageView(context, dp(36).toFloat()).apply { setImageBitmap(caller.photo) }
        }
        frame.addView(photo, FrameLayout.LayoutParams(match, match))
        improvePhoto(photo, fill)

        // Dark edges keep the text and buttons readable on bright photos.
        frame.addView(shade(GradientDrawable.Orientation.TOP_BOTTOM), FrameLayout.LayoutParams(match, dp(240), Gravity.TOP))
        frame.addView(shade(GradientDrawable.Orientation.BOTTOM_TOP), FrameLayout.LayoutParams(match, dp(340), Gravity.BOTTOM))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(56), dp(64), dp(56), 0)
            addView(text(when {
                isPreview -> "Örnek görünüm"
                outgoing -> "Aranıyor…"
                else -> "Gelen arama"
            }, 15f, bold = false))
            addView(text(caller.name, 34f, bold = true))
            addView(text(caller.number, 17f, bold = false))
        }
        frame.addView(header, FrameLayout.LayoutParams(match, wrap, Gravity.TOP))

        if (outgoing) {
            // The call is already running: any touch gives way to the phone's own buttons.
            frame.contentDescription = "Fotoğrafı kapat"
            frame.setOnClickListener { close() }
            val note = text("Hoparlör ve tuşlar için dokun", 15f, bold = false)
            frame.addView(note, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM).apply { bottomMargin = dp(72) })
            return frame
        }

        val hint = text("Açmak veya reddetmek için düğmeyi çek", 14f, bold = false).apply { alpha = 0f }
        val showHint = {
            hint.animate().cancel()
            hint.alpha = 1f
            hint.animate().alpha(0f).setStartDelay(1800).setDuration(400).start()
        }
        val buttons = FrameLayout(context).apply {
            clipChildren = false
            addView(
                SwipeButton(context, 0xFF1E9E4A.toInt(), hangUp = false, "Cevapla", showHint, ::answer),
                FrameLayout.LayoutParams(wrap, wrap, Gravity.START),
            )
            addView(
                SwipeButton(context, 0xFFE5372B.toInt(), hangUp = true, "Reddet", showHint, ::reject),
                FrameLayout.LayoutParams(wrap, wrap, Gravity.END),
            )
        }
        frame.addView(buttons, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM).apply { bottomMargin = dp(84) })
        frame.addView(hint, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM).apply { bottomMargin = dp(300) })

        val panel = messagePanel()
        frame.addView(messageHandle(panel), FrameLayout.LayoutParams(match, dp(64), Gravity.BOTTOM).apply { bottomMargin = dp(36) })

        val hide = text("✕", 24f, bold = false).apply {
            gravity = Gravity.CENTER
            contentDescription = "Fotoğrafı kapat"
            setOnClickListener { close() }
        }
        frame.addView(hide, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.END).apply { topMargin = dp(40) })
        frame.addView(panel, FrameLayout.LayoutParams(match, wrap, Gravity.BOTTOM))
        return frame
    }

    /** "Mesaj gönder": opens by pulling it up or by tapping. */
    @SuppressLint("ClickableViewAccessibility")
    private fun messageHandle(panel: View) = text("︿\nMesaj gönder", 15f, bold = false).apply {
        gravity = Gravity.CENTER
        contentDescription = "Mesaj gönder"
        val open = {
            if (panel.visibility != View.VISIBLE) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                panel.visibility = View.VISIBLE
                panel.translationY = dp(360).toFloat()
                panel.animate().translationY(0f).setDuration(220).start()
            }
        }
        setOnClickListener { open() }
        var startY = 0f
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = event.rawY
                MotionEvent.ACTION_MOVE -> if (startY - event.rawY > dp(24)) open()
                MotionEvent.ACTION_UP -> if (abs(startY - event.rawY) < dp(24)) view.performClick()
            }
            true
        }
    }

    private fun messagePanel() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        isClickable = true
        tag = "messages"
        setPadding(dp(20), dp(12), dp(20), dp(56))
        background = GradientDrawable().apply {
            setColor(0xFF1C1C1E.toInt())
            val r = dp(28).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        val row = { label: String, onClick: () -> Unit ->
            addView(
                text(label, 17f, bold = false).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    minHeight = dp(54)
                    setOnClickListener { onClick() }
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
        }
        addView(text("Reddet ve mesaj gönder", 14f, bold = true).apply { setPadding(0, dp(8), 0, dp(8)) })
        QuickReply.load(context).forEach { message -> row(message) { rejectWithMessage(message) } }
        row("✎  Başka bir mesaj yaz") { rejectWithMessage("") }
        row("Vazgeç") { visibility = View.GONE }
    }

    private fun image(bitmap: Bitmap, scale: ImageView.ScaleType) = ImageView(context).apply {
        setImageBitmap(bitmap)
        scaleType = scale
    }

    private fun blurSource(bitmap: Bitmap): Bitmap =
        Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(bitmap, 24, 24, true), 240, 240, true)

    private fun shade(direction: GradientDrawable.Orientation) = View(context).apply {
        background = GradientDrawable(direction, intArrayOf(0xB3000000.toInt(), Color.TRANSPARENT))
    }

    private fun text(value: String, size: Float, bold: Boolean) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_HORIZONTAL
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val MAX_WIDTH_PX = 1440
    }
}

/** Fits the picture and fades its top and bottom edge into whatever is behind it. */
@SuppressLint("ViewConstructor")
private class SoftEdgeImageView(context: Context, private val fade: Float) : ImageView(context) {
    private val eraser = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    init {
        scaleType = ScaleType.FIT_CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val picture = drawable ?: return
        val bounds = RectF(picture.bounds).also { imageMatrix.mapRect(it) }
        // Fills the height already: there is nothing to blend into.
        if (bounds.top < 1f) return super.onDraw(canvas)
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.onDraw(canvas)
        erase(canvas, bounds.top, bounds.top + fade)
        erase(canvas, bounds.bottom, bounds.bottom - fade)
        canvas.restoreToCount(layer)
    }

    private fun erase(canvas: Canvas, edge: Float, inner: Float) {
        eraser.shader = LinearGradient(0f, edge, 0f, inner, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        // One pixel further out, so no hard line remains from rounding.
        canvas.drawRect(0f, minOf(edge, inner) - 1, width.toFloat(), maxOf(edge, inner) + 1, eraser)
    }
}
