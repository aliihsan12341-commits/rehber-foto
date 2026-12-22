package de.picsync.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot

/**
 * Round call button that must be dragged outwards. A plain tap does nothing except show the hint,
 * so calls are not answered from a pocket. Screen readers can trigger it with a normal click.
 */
@SuppressLint("ViewConstructor")
class SwipeButton(
    context: Context,
    private val color: Int,
    private val hangUp: Boolean,
    label: String,
    private val onHint: () -> Unit,
    private val onTrigger: () -> Unit,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val radius = 36 * density
    private val reach = 96 * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pulse = 0f
    private var drag = 0f
    private var downX = 0f
    private var downY = 0f
    private var fired = false

    private val pulsing = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600
        repeatCount = ValueAnimator.INFINITE
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            pulse = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        contentDescription = label
        isClickable = true
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val size = ((reach + 12 * density) * 2).toInt()
        setMeasuredDimension(resolveSize(size, widthSpec), size)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pulsing.start()
    }

    override fun onDetachedFromWindow() {
        pulsing.cancel()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Only the button itself starts a drag, not the empty area around it.
                if (hypot(event.x - width / 2f, event.y - height / 2f) > radius * 1.3f) return false
                downX = event.x
                downY = event.y
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
            MotionEvent.ACTION_MOVE -> {
                drag = (hypot(event.x - downX, event.y - downY) / reach).coerceIn(0f, 1f)
                invalidate()
                if (drag >= 1f) fire()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!fired && drag < 0.15f && event.actionMasked == MotionEvent.ACTION_UP) onHint()
                drag = 0f
                invalidate()
            }
        }
        return true
    }

    /** Not reached by touch, only by accessibility services. */
    override fun performClick(): Boolean {
        super.performClick()
        fire()
        return true
    }

    private fun fire() {
        if (fired) return
        fired = true
        performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS,
        )
        onTrigger()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        paint.style = Paint.Style.FILL
        if (drag > 0f) {
            paint.color = withAlpha(color, 90)
            canvas.drawCircle(cx, cy, radius + (reach - radius) * drag, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = withAlpha(Color.WHITE, 160)
            canvas.drawCircle(cx, cy, reach, paint)
            paint.style = Paint.Style.FILL
        } else {
            paint.color = withAlpha(color, ((1f - pulse) * 130).toInt())
            canvas.drawCircle(cx, cy, radius * (1f + 0.55f * pulse), paint)
        }
        paint.color = color
        canvas.drawCircle(cx, cy, radius, paint)
        drawHandset(canvas, cx, cy)
    }

    /** Simple own handset drawing: a bent bar with two thick ends. */
    private fun drawHandset(canvas: Canvas, cx: Float, cy: Float) {
        canvas.save()
        canvas.rotate(if (hangUp) 0f else -135f, cx, cy)
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 6 * density
        val r = 15 * density
        val top = cy - 5 * density
        canvas.drawArc(cx - r, top, cx + r, top + 1.5f * r, 190f, 160f, false, paint)
        paint.style = Paint.Style.FILL
        val endW = 5 * density
        val endTop = cy + 1 * density
        val endBottom = cy + 10 * density
        canvas.drawRoundRect(cx - r - endW, endTop, cx - r + endW, endBottom, 3 * density, 3 * density, paint)
        canvas.drawRoundRect(cx + r - endW, endTop, cx + r + endW, endBottom, 3 * density, 3 * density, paint)
        canvas.restore()
    }

    private fun withAlpha(c: Int, alpha: Int) = Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c))
}
