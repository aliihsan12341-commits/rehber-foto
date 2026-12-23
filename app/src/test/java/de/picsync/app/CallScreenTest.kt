package de.picsync.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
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
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class CallScreenTest {
    private companion object { const val HEIGHT = 2673 * 45 / 100 }

    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun photo() = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 640f, 640f, 0xFF3A7BD5.toInt(), 0xFFF2994A.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 640f, 640f, p)
        p.shader = null
        p.color = 0xFFF3D2B3.toInt(); c.drawCircle(320f, 270f, 130f, p)
        p.color = 0xFF2B2B40.toInt(); c.drawOval(120f, 420f, 520f, 800f, p)
    }

    /** The photo exactly as it lies on a 1233x2673 screen; everything outside stays red. */
    private fun shot(name: String, picture: Bitmap = photo()): Bitmap {
        val v = CallOverlay(activity, Caller("Ayşe Yılmaz", "+90 532 000 00 00", picture)).buildView(HEIGHT)
        activity.setContentView(v)
        shadowOf(Looper.getMainLooper()).idle()
        v.measure(exactly(1233), exactly(HEIGHT)); v.layout(0, 0, 1233, HEIGHT)
        val b = Bitmap.createBitmap(1233, 2673, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve(name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }

    private fun exactly(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)

    private fun windows(seeThrough: Boolean) = WindowInspector.getGlobalWindowViews().filter {
        val p = it.layoutParams as? WindowManager.LayoutParams
        p?.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY &&
            (p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0) == seeThrough
    }

    /** The photo windows. The see-through part below must always come and go together with them. */
    private fun overlays() = windows(seeThrough = false).also {
        assertEquals(if (CallPhoto.isToBottom(activity)) it.size else 0, windows(seeThrough = true).size)
    }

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

    private fun params() = overlays().single().layoutParams as WindowManager.LayoutParams

    @Test fun photoEndsAboveThePhonesButtonsAndLetsTouchesThrough() {
        for (percent in listOf(55, 40)) {
            CallPhoto.setHeightPercent(activity, percent)
            val w = watch(outgoing = true)
            state(TelephonyManager.CALL_STATE_OFFHOOK)
            val screen = activity.windowManager.maximumWindowMetrics.bounds.height()
            assertEquals(screen * percent / 100, params().height)
            assertEquals(Gravity.TOP, params().gravity)
            val through = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            assertEquals(through, params().flags and through)
            state(TelephonyManager.CALL_STATE_IDLE)
            assertEquals("$w", 0, overlays().size)
        }
    }

    @Test fun continuationReachesTheBottomAndLetsEveryTouchThrough() {
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        val screen = activity.windowManager.maximumWindowMetrics.bounds.height()
        val lower = windows(seeThrough = true).single().layoutParams as WindowManager.LayoutParams
        assertTrue("no gap to the photo", lower.y < params().height)
        assertEquals("down to the last line", screen, lower.y + lower.height)
        assertTrue("Android blocks touches above 0.8, was ${lower.alpha}", lower.alpha <= 0.8f)
    }

    @Test fun continuationCanBeSwitchedOff() {
        CallPhoto.setToBottom(activity, false)
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(1, overlays().size)
        state(TelephonyManager.CALL_STATE_IDLE)
        assertEquals(0, overlays().size)
    }

    @Test fun buttonsAndMessagesLieUntouchedInFrontOfThePhoto() {
        val fade = 168
        val v = CallOverlay(activity, Caller("A", "1", photo())).buildLower(HEIGHT, 2673)
        val h = 2673 - HEIGHT + fade
        v.measure(exactly(1233), exactly(h)); v.layout(0, 0, 1233, h)
        val b = Bitmap.createBitmap(1233, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        assertEquals("solid behind the photo's edge", 255, Color.alpha(b.getPixel(600, 10)))
        // Samsung's outermost contents: the panel at 7 % of the width, "send message" in the last lines.
        for (x in listOf(1233 * 7 / 100, 600, 1233 * 93 / 100)) for (y in listOf(fade + 100, h / 2, h - 2)) {
            assertEquals("nothing may cover $x,$y", 0, Color.alpha(b.getPixel(x, y)))
        }
        assertEquals("first line in the middle", 0, Color.alpha(b.getPixel(600, fade + 2)))
        val left = b.getPixel(10, h / 2)
        val right = b.getPixel(1222, h / 2)
        assertEquals("photo goes on beside the card", 255, Color.alpha(left) and Color.alpha(right))
        assertTrue("sides keep their own colour", Color.red(right) > Color.red(left) + 40)
    }

    @Test fun defaultHeightLeavesSamsungsButtonsFree() {
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "samsung")
        // Measured on One UI 8, 8.5 and a Galaxy S25: the first button starts at 46 % of the screen.
        assertTrue(CallPhoto.defaultHeight() <= 45)
        // Its keypad starts at 21 %.
        assertTrue(CallPhoto.smallHeight() <= 21)
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "Google")
        assertEquals(55, CallPhoto.defaultHeight())
    }

    @Test fun heightSavedByAnOlderVersionCannotHideTheButtons() {
        for ((maker, expected) in listOf("samsung" to 45, "Google" to 55)) {
            ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", maker)
            activity.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("call_photo_height", 70).commit()
            assertEquals(maker, expected, CallPhoto.heights().last)
            for (outgoing in listOf(true, false)) {
                watch(outgoing)
                state(if (outgoing) TelephonyManager.CALL_STATE_OFFHOOK else TelephonyManager.CALL_STATE_RINGING)
                assertEquals("$maker outgoing=$outgoing", expected.toFloat(), percent(), 0.1f)
                state(TelephonyManager.CALL_STATE_IDLE)
            }
        }
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "Google")
    }

    @Test fun lowerEdgeFadesAndNothingIsDrawnBelow() {
        val b = shot("fotograf.png")
        assertEquals(Color.RED, b.getPixel(600, HEIGHT + 1))
        assertEquals(Color.RED, b.getPixel(600, 2600))
        assertTrue("last line is nearly invisible", Color.red(b.getPixel(600, HEIGHT - 1)) > 245)
        assertTrue("photo itself is solid", Color.red(b.getPixel(20, HEIGHT / 2)) < 200)
    }

    @Test fun outgoingPhotoStaysUntilHangUp() {
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MINUTES)
        assertEquals(1, overlays().size)
        state(TelephonyManager.CALL_STATE_IDLE)
        assertEquals(0, overlays().size)
    }

    @Test fun incomingPhotoStaysAfterAnsweringUntilHangUp() {
        watch(outgoing = false)
        state(TelephonyManager.CALL_STATE_RINGING)
        assertEquals(1, overlays().size)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(1, overlays().size)
        state(TelephonyManager.CALL_STATE_IDLE)
        assertEquals(0, overlays().size)
    }

    @Test fun rejectedOrMissedCallRemovesThePhoto() {
        watch(outgoing = false)
        state(TelephonyManager.CALL_STATE_RINGING)
        state(TelephonyManager.CALL_STATE_IDLE)
        assertEquals(0, overlays().size)
    }

    @Test fun anotherCallerRemovesThePhoto() {
        for (outgoing in listOf(true, false)) {
            watch(outgoing)
            if (!outgoing) state(TelephonyManager.CALL_STATE_RINGING)
            state(TelephonyManager.CALL_STATE_OFFHOOK)
            assertEquals(1, overlays().size)
            state(TelephonyManager.CALL_STATE_RINGING)
            assertEquals("outgoing=$outgoing", 0, overlays().size)
        }
    }

    private fun tap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            overlays().single().dispatchTouchEvent(MotionEvent.obtain(now, now, action, x, y, 0))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun onlyTheCrossClosesItAndThenForTheRestOfTheCall() {
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        val v = overlays().single()
        val width = 1233
        v.measure(exactly(width), exactly(HEIGHT)); v.layout(0, 0, width, HEIGHT)
        for ((x, y) in listOf(600f to 700f, 600f to 200f, 20f to 20f, 1200f to 1100f)) {
            tap(x, y)
            assertEquals("photo touched at $x,$y", 1, overlays().size)
        }
        val cross = ArrayList<View>().also { v.findViewsWithText(it, "Fotoğrafı kapat", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.single()
        tap(cross.left + cross.width / 2f, cross.top + cross.height / 2f)
        assertEquals(0, overlays().size)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(0, overlays().size)
    }

    /** What Android reports when the user presses something in the phone app. */
    private fun touchPhoneApp(waitMs: Long = 2_000) {
        val now = SystemClock.uptimeMillis()
        overlays().single().dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(waitMs, TimeUnit.MILLISECONDS)
    }

    private fun percent() = params().height * 100f / activity.windowManager.maximumWindowMetrics.bounds.height()

    @Test fun keypadGetsRoomAndTouchingTheSmallPhotoEnlargesIt() {
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals(CallPhoto.defaultHeight().toFloat(), percent(), 0.1f)
        touchPhoneApp()
        assertEquals(CallPhoto.smallHeight().toFloat(), percent(), 0.1f)
        repeat(5) { touchPhoneApp() }
        assertEquals("stays small while typing", CallPhoto.smallHeight().toFloat(), percent(), 0.1f)
        touchPhoneApp(waitMs = 300)
        overlays().single().performClick()
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertEquals("the last key does not shrink it again", CallPhoto.defaultHeight().toFloat(), percent(), 0.1f)
        state(TelephonyManager.CALL_STATE_IDLE)
        assertEquals(0, overlays().size)
    }

    @Test fun muteAndSpeakerDoNotMoveThePhoto() {
        val audio = activity.getSystemService(AudioManager::class.java)
        watch(outgoing = true)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        for (muted in listOf(true, false)) {
            touchPhoneApp(waitMs = 50)
            audio.isMicrophoneMute = muted
            shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            assertEquals("mute=$muted", CallPhoto.defaultHeight().toFloat(), percent(), 0.1f)
        }
        for (action in listOf(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED, AudioManager.ACTION_SPEAKERPHONE_STATE_CHANGED)) {
            shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS)
            // The phone was faster than the message about the touch.
            activity.sendBroadcast(Intent(action))
            shadowOf(Looper.getMainLooper()).idle()
            touchPhoneApp()
            assertEquals(action, CallPhoto.defaultHeight().toFloat(), percent(), 0.1f)
        }
    }

    @Test fun answeringKeepsItLargeAndMessagesGetRoom() {
        watch(outgoing = false)
        state(TelephonyManager.CALL_STATE_RINGING)
        touchPhoneApp(waitMs = 1_000)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertEquals("answered", CallPhoto.defaultHeight().toFloat(), percent(), 0.1f)
        state(TelephonyManager.CALL_STATE_IDLE)

        watch(outgoing = false)
        state(TelephonyManager.CALL_STATE_RINGING)
        touchPhoneApp()
        assertEquals("message list open", CallPhoto.smallHeight().toFloat(), percent(), 0.1f)
        state(TelephonyManager.CALL_STATE_OFFHOOK)
        assertEquals("answered after all", CallPhoto.defaultHeight().toFloat(), percent(), 0.1f)
        touchPhoneApp(waitMs = 300)
        state(TelephonyManager.CALL_STATE_IDLE)
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertEquals("hanging up leaves nothing", 0, overlays().size)
    }

    @Test fun leavingTheCallScreenClosesIt() {
        for ((reason, left) in listOf("homekey" to 0, "recentapps" to 0, "voiceinteraction" to 1)) {
            watch(outgoing = true)
            state(TelephonyManager.CALL_STATE_OFFHOOK)
            @Suppress("DEPRECATION")
            activity.sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra("reason", reason))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(reason, left, overlays().size)
            state(TelephonyManager.CALL_STATE_IDLE)
        }
    }

    @Test fun callThatNeverStartsLeavesNothingBehind() {
        watch(outgoing = false)
        shadowOf(Looper.getMainLooper()).idleFor(11, TimeUnit.SECONDS)
        state(TelephonyManager.CALL_STATE_RINGING)
        assertEquals(0, overlays().size)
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
