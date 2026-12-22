package de.picsync.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class CallScreenTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private var closed = 0

    private fun photo() = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 640f, 640f, 0xFF3A7BD5.toInt(), 0xFFF2994A.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 640f, 640f, p)
        p.shader = null
        p.color = 0xFFF3D2B3.toInt(); c.drawCircle(320f, 270f, 130f, p)
        p.color = 0xFF2B2B40.toInt(); c.drawOval(120f, 420f, 520f, 800f, p)
    }

    private fun screen(): View {
        val v = CallOverlay(activity, Caller("Ayşe Yılmaz", "+90 532 000 00 00", photo()), isPreview = true) { closed++ }.buildView()
        activity.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        v.measure(exactly(1233), exactly(2673)); v.layout(0, 0, 1233, 2673)
        return v
    }

    private fun exactly(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun View.named(d: String) = all(this).first { it.contentDescription == d }
    private fun View.labelled(t: String) = all(this).first { it is TextView && it.text.toString() == t }

    private fun View.touch(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(now, now, action, x, y, 0)
        dispatchTouchEvent(e); e.recycle()
    }

    private fun shot(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve(name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun tapDoesNotTriggerButDragDoes() {
        for (name in listOf("Cevapla", "Reddet")) {
            closed = 0
            val b = screen().named(name)
            val cx = b.width / 2f; val cy = b.height / 2f
            b.touch(MotionEvent.ACTION_DOWN, cx, cy); b.touch(MotionEvent.ACTION_UP, cx, cy)
            assertEquals("tap must not act: $name", 0, closed)
            b.touch(MotionEvent.ACTION_DOWN, cx, cy); b.touch(MotionEvent.ACTION_MOVE, cx + 100, cy); b.touch(MotionEvent.ACTION_UP, cx + 100, cy)
            assertEquals("short drag must not act: $name", 0, closed)
            b.touch(MotionEvent.ACTION_DOWN, cx, cy); b.touch(MotionEvent.ACTION_MOVE, cx + 320, cy); b.touch(MotionEvent.ACTION_MOVE, cx + 340, cy)
            assertEquals("full drag acts once: $name", 1, closed)
        }
    }

    @Test fun messagePanelOpensBySwipeAndTapAndSendsOnce() {
        val v = screen()
        val panel = v.findViewWithTag<View>("messages")
        val handle = v.named("Mesaj gönder")
        assertEquals(View.GONE, panel.visibility)
        handle.touch(MotionEvent.ACTION_DOWN, 300f, 100f); handle.touch(MotionEvent.ACTION_MOVE, 300f, -200f)
        assertEquals(View.VISIBLE, panel.visibility)
        v.labelled("Vazgeç").performClick()
        assertEquals(View.GONE, panel.visibility)
        handle.touch(MotionEvent.ACTION_DOWN, 300f, 100f); handle.touch(MotionEvent.ACTION_UP, 300f, 100f)
        assertEquals(View.VISIBLE, panel.visibility)
        val message = v.labelled(QuickReply.DEFAULTS[0])
        message.performClick(); message.performClick()
        assertEquals(1, closed)
    }

    private fun overlays() = WindowInspector.getGlobalWindowViews()
        .filter { (it.layoutParams as? WindowManager.LayoutParams)?.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY }

    private fun state(s: Int) {
        shadowOf(activity.getSystemService(TelephonyManager::class.java)).setCallState(s)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun watch(outgoing: Boolean) = CallWatcher(activity, outgoing).also {
        state(TelephonyManager.CALL_STATE_IDLE)
        it.start()
        it.onCallerLoaded(Caller("Ayşe Yılmaz", "+90 532 000 00 00", photo()))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("nothing before the call starts", 0, overlays().size)
    }

    @Test fun outgoingPhotoShowsThenLeavesByItself() {
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(1, overlays().size)
        shadowOf(Looper.getMainLooper()).idleFor(7, TimeUnit.SECONDS)
        assertEquals(1, overlays().size)
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        assertEquals(0, overlays().size)
    }

    @Test fun outgoingPhotoLeavesOnTouchAndHangUp() {
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        overlays().single().performClick()
        assertEquals(0, overlays().size)
        state(TelephonyManager.CALL_STATE_IDLE)

        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(1, overlays().size)
        state(TelephonyManager.CALL_STATE_IDLE)
        assertEquals(0, overlays().size)
    }

    @Test fun incomingPhotoStaysWhileRingingAndLeavesWhenAnswered() {
        watch(outgoing = false)
        state(TelephonyManager.CALL_STATE_RINGING)
        shadowOf(Looper.getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        assertEquals(1, overlays().size)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(0, overlays().size)
    }

    @Test fun outgoingScreenHasNoAnswerButtons() {
        val v = CallOverlay(activity, Caller("Ayşe Yılmaz", "+90 532 000 00 00", photo()), isPreview = false, outgoing = true).buildView()
        activity.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        v.measure(exactly(1233), exactly(2673)); v.layout(0, 0, 1233, 2673)
        assertTrue(all(v).none { it is SwipeButton })
        shot(v, "giden.png")
    }

    @Test fun screenshots() {
        val v = screen(); shot(v, "arama.png")
        val b = v.named("Cevapla")
        b.touch(MotionEvent.ACTION_DOWN, b.width / 2f, b.height / 2f); b.touch(MotionEvent.ACTION_MOVE, b.width / 2f + 200, b.height / 2f)
        shot(v, "cekerken.png")
        b.touch(MotionEvent.ACTION_CANCEL, 0f, 0f)
        v.findViewWithTag<View>("messages").apply { visibility = View.VISIBLE }
        v.measure(exactly(1233), exactly(2673)); v.layout(0, 0, 1233, 2673)
        shot(v, "mesaj.png")
    }

    @Test fun quickRepliesAreSavedAndCleaned() {
        val c: Context = activity
        assertEquals(QuickReply.DEFAULTS, QuickReply.load(c))
        QuickReply.save(c, listOf(" bir\niki ", "", "üç"))
        assertEquals(listOf("bir iki", "üç"), QuickReply.load(c))
    }

    @Test fun enhancerKeepsFlatColorAndSize() {
        val flat = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 100, 50)) }
        val out = PhotoEnhancer.enhance(flat, 90, 200)!!
        assertEquals(90, out.width); assertEquals(200, out.height)
        for (x in listOf(0, 45, 89)) for (y in listOf(0, 100, 199)) assertEquals(Color.rgb(200, 100, 50), out.getPixel(x, y))
        assertNull(PhotoEnhancer.enhance(flat, 32, 32))
        val t = System.nanoTime()
        assertNotNull(PhotoEnhancer.enhance(photo(), 1440, 1440))
        val ms = (System.nanoTime() - t) / 1_000_000
        println("enhance 1440x1440: $ms ms"); assertTrue(ms < 5000)
    }
}
