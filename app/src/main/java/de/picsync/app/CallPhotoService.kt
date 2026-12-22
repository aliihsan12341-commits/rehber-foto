package de.picsync.app

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.concurrent.thread

/**
 * Told by the system about every incoming and outgoing call. Never blocks or changes a call; it
 * only looks up the other person's contact photo and shows it above the phone's own buttons.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class CallPhotoService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        // Answer first: the phone only starts ringing once the call has been let through.
        respondToCall(details, CallResponse.Builder().build())
        val outgoing = when (details.callDirection) {
            Call.Details.DIRECTION_INCOMING -> false
            Call.Details.DIRECTION_OUTGOING -> true
            else -> return
        }
        if (outgoing && !CallPhoto.isOutgoing(this)) return
        // The answer buttons may be in a small window at the top then; never cover them.
        if (!outgoing && !CallPhoto.isWhileInUse(this) && inUse()) return
        val number = details.handle?.schemeSpecificPart
        if (number.isNullOrBlank() || !CallPhoto.isEnabled(this) || !Settings.canDrawOverlays(this)) return

        val app = applicationContext as PicSyncApp
        val watcher = CallWatcher(app, outgoing)
        watcher.start()
        thread(name = "call-photo") {
            val caller = runCatching { app.contacts.findCaller(number) }.getOrNull()
            watcher.onCallerLoaded(caller)
        }
    }

    private fun inUse() = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked
}

object CallPhoto {
    private const val KEY_ENABLED = "call_photo"
    private const val KEY_OUTGOING = "call_photo_outgoing"
    private const val KEY_IN_USE = "call_photo_in_use"
    private const val KEY_HEIGHT = "call_photo_height"
    private const val KEY_TO_BOTTOM = "call_photo_to_bottom"
    /** Samsung's buttons start at 47 % of the screen. Profile photos are square, so this shows nearly all of one. */
    const val DEFAULT_HEIGHT = 45
    val HEIGHTS = 30..70

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)
    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()

    /** Also show the photo when the user is the one calling. */
    fun isOutgoing(context: Context) = prefs(context).getBoolean(KEY_OUTGOING, true)
    fun setOutgoing(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_OUTGOING, on).apply()

    /** Also show it for calls that come in while the phone is being used. */
    fun isWhileInUse(context: Context) = prefs(context).getBoolean(KEY_IN_USE, false)
    fun setWhileInUse(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_IN_USE, on).apply()

    /** Let the photo's colours go on behind the phone's buttons. */
    fun isToBottom(context: Context) = prefs(context).getBoolean(KEY_TO_BOTTOM, true)
    fun setToBottom(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_TO_BOTTOM, on).apply()

    /** Part of the screen the photo covers, from the top. */
    fun heightPercent(context: Context) = prefs(context).getInt(KEY_HEIGHT, DEFAULT_HEIGHT).coerceIn(HEIGHTS)
    fun setHeightPercent(context: Context, percent: Int) = prefs(context).edit().putInt(KEY_HEIGHT, percent).apply()
}

/**
 * Shows the overlay once the call is under way AND the photo is loaded. It stays until the call ends,
 * the user closes it with the ✕ or leaves the call screen, or somebody else calls in between.
 * All state is touched on the main thread only.
 */
internal class CallWatcher(private val context: Context, private val outgoing: Boolean) {
    private val main = Handler(Looper.getMainLooper())
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private var overlay: CallOverlay? = null
    private var caller: Caller? = null
    private var active = false
    private var answered = false
    private var finished = false
    private var unregister: () -> Unit = {}

    fun start() = main.post {
        try {
            register()
        } catch (e: SecurityException) {
            Log.w("PicSync", "phone state permission missing", e)
            finish()
            return@post
        }
        // If the call never starts (blocked elsewhere, cancelled), clean up.
        main.postDelayed({ if (!active) finish() }, NO_CALL_TIMEOUT_MS)
    }

    fun onCallerLoaded(result: Caller?) = main.post {
        if (result == null) finish() else {
            caller = result
            showIfReady()
        }
    }

    private fun onState(state: Int) {
        if (finished) return
        when (state) {
            // During a call this is somebody else, whose own photo may follow.
            TelephonyManager.CALL_STATE_RINGING -> if (outgoing || answered) finish() else activate()
            TelephonyManager.CALL_STATE_OFFHOOK -> when {
                outgoing -> activate()
                active -> answered = true
                // A second call while talking: leave the phone's own screen alone.
                else -> finish()
            }
            // The first report may still be "idle" because screening runs before the call starts.
            TelephonyManager.CALL_STATE_IDLE -> if (active) finish()
        }
    }

    private fun activate() {
        active = true
        showIfReady()
    }

    private fun showIfReady() {
        val c = caller ?: return
        if (finished || !active || overlay != null) return
        overlay = CallOverlay(context, c, onClosed = ::finish).also {
            if (!it.show()) finish()
        }
    }

    private fun finish() {
        if (finished) return
        finished = true
        unregister()
        overlay?.dismiss()
        overlay = null
        caller = null
    }

    private fun register() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = onState(state)
            }
            telephony.registerTelephonyCallback(context.mainExecutor, callback)
            unregister = { telephony.unregisterTelephonyCallback(callback) }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) = onState(state)
            }
            @Suppress("DEPRECATION")
            telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            @Suppress("DEPRECATION")
            unregister = { telephony.listen(listener, PhoneStateListener.LISTEN_NONE) }
        }
    }

    private companion object {
        const val NO_CALL_TIMEOUT_MS = 10_000L
    }
}
