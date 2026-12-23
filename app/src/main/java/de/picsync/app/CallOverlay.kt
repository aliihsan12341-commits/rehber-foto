package de.picsync.app

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import kotlin.math.min

/**
 * Photo over the upper part of the phone's own call screen. The window ends above the phone's
 * buttons, so those stay visible and receive every touch below the photo. Touching the photo does
 * nothing, so it cannot vanish by accident; only the ✕ closes it.
 * A second, see-through window carries the photo on to the bottom; every touch goes through it to the buttons.
 * [shrink] makes room for the phone's keypad or message box; touching the small photo enlarges it again.
 */
class CallOverlay(
    private val context: Context,
    private val caller: Caller,
    private val onClosed: () -> Unit = {},
    /** The user touched the phone app. Android does not tell where. */
    private val onTouchedElsewhere: () -> Unit = {},
    /** The user touched the small photo to have it large again. */
    private val onEnlarged: () -> Unit = {},
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var lower: View? = null
    private var small = false

    /** The user leaves the call screen: do not cover whatever they open next. */
    private val leaving = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.getStringExtra("reason") in LEAVING) close()
        }
    }

    fun show(): Boolean {
        if (!place(CallPhoto.heightPercent(context))) return false
        @Suppress("DEPRECATION")
        val filter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        // Sent by the system itself, which counts as another app.
        ContextCompat.registerReceiver(context, leaving, filter, ContextCompat.RECEIVER_EXPORTED)
        return true
    }

    fun shrink() = resize(true)

    fun enlarge() = resize(false)

    private fun resize(toSmall: Boolean) {
        if (root == null || small == toSmall) return
        small = toSmall
        if (!place(if (toSmall) CallPhoto.smallHeight() else CallPhoto.heightPercent(context))) onClosed()
    }

    /** Puts the photo up in this size. The previous one goes only afterwards, so nothing flashes in between. */
    private fun place(percent: Int): Boolean {
        val old = listOfNotNull(root, lower)
        root = null
        lower = null
        val screen = screenHeight()
        val height = screen * percent / 100
        val view = buildView(height)
        if (CallPhoto.isToBottom(context)) showLower(height, screen)
        val shown = try {
            windows.addView(view, params(height, WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH))
            root = view
            true
        } catch (e: RuntimeException) {
            Log.w("PicSync", "cannot show call photo", e)
            removeWindows()
            false
        }
        old.forEach { runCatching { windows.removeViewImmediate(it) } }
        return shown
    }

    /** Only decoration: if it cannot be shown, the photo itself still is. */
    private fun showLower(height: Int, screen: Int) {
        val view = buildLower(height, screen)
        val top = height - view.dp(FADE_DP)
        val params = params(screen - top, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            y = top
            alpha = seeThrough()
        }
        try {
            windows.addView(view, params)
            lower = view
        } catch (e: RuntimeException) {
            Log.w("PicSync", "cannot continue call photo", e)
        }
    }

    /** Android only passes touches on to the phone app through windows up to this strength. */
    private fun seeThrough(): Float {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return MAX_OPACITY
        return min(MAX_OPACITY, context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch)
    }

    private fun params(height: Int, extraFlags: Int = 0): WindowManager.LayoutParams {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            @Suppress("DEPRECATION")
            // Not focusable: volume and power keys keep silencing the ringtone as usual.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                extraFlags,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP
        params.title = "Rehber Foto"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return params
    }

    fun dismiss() {
        runCatching { context.unregisterReceiver(leaving) }
        removeWindows()
    }

    private fun removeWindows() {
        listOfNotNull(root, lower).forEach { runCatching { windows.removeViewImmediate(it) } }
        root = null
        lower = null
    }

    private fun close() {
        dismiss()
        onClosed()
    }

    private fun screenHeight(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        windows.maximumWindowMetrics.bounds.height()
    } else {
        @Suppress("DEPRECATION")
        DisplayMetrics().also { windows.defaultDisplay.getRealMetrics(it) }.heightPixels
    }

    @SuppressLint("ClickableViewAccessibility")
    internal fun buildView(height: Int): View {
        val frame = CallPhotoView(context, caller, height, small)
        frame.setOnTouchListener { _, event ->
            (event.actionMasked == MotionEvent.ACTION_OUTSIDE).also { if (it) onTouchedElsewhere() }
        }
        if (small) {
            frame.setOnClickListener {
                onEnlarged()
                enlarge()
            }
        }
        val cross = label(context, "✕", 22f).apply {
            gravity = Gravity.CENTER
            contentDescription = "Fotoğrafı kapat"
            setOnClickListener { close() }
        }
        val size = frame.dp(56)
        frame.addView(cross, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply { topMargin = frame.dp(36) })
        return frame
    }

    internal fun buildLower(height: Int, screen: Int): View {
        val width = context.resources.displayMetrics.widthPixels
        val fade = (FADE_DP * context.resources.displayMetrics.density).toInt()
        return PhotoContinuation(context, caller.photo, width, height, fade, screen - height + fade)
    }

    private companion object {
        const val MAX_OPACITY = 0.8f
        val LEAVING = setOf("homekey", "recentapps")
    }
}
