package de.picsync.app

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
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
 * only looks up the other person's contact photo and shows it full screen.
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
}

object CallPhoto {
    private const val KEY_ENABLED = "call_photo"
    private const val KEY_OUTGOING = "call_photo_outgoing"
    private const val KEY_FILL = "call_photo_fill"

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)
    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()

    /** Also show the photo when the user is the one calling. */
    fun isOutgoing(context: Context) = prefs(context).getBoolean(KEY_OUTGOING, true)
    fun setOutgoing(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_OUTGOING, on).apply()

    /** Crop the picture to the whole screen instead of showing it sharp on a blurred backdrop. */
    fun isFill(context: Context) = prefs(context).getBoolean(KEY_FILL, false)
    fun setFill(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_FILL, on).apply()
}

/**
 * Shows the overlay once the call is under way AND the photo is loaded. Incoming: removed as soon as
 * the call is answered or ends. Outgoing: removed after a few seconds, on touch or when the call ends,
 * because Android does not tell when the other side picks up and the phone's own buttons are needed.
 * All state is touched on the main thread only.
 */
internal class CallWatcher(private val context: Context, private val outgoing: Boolean) {
    private val main = Handler(Looper.getMainLooper())
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private var overlay: CallOverlay? = null
    private var caller: Caller? = null
    private var active = false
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
        main.postDelayed({ finish() }, MAX_SHOW_MS)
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
            // Outgoing: somebody else is calling right now, their call matters more.
            TelephonyManager.CALL_STATE_RINGING -> if (outgoing) finish() else activate()
            // Incoming: answered, or already in another call. Leave the phone's own screen alone.
            TelephonyManager.CALL_STATE_OFFHOOK -> if (outgoing) activate() else finish()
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
        overlay = CallOverlay(context, c, isPreview = false, outgoing = outgoing, onClosed = ::finish).also {
            if (!it.show()) finish() else if (outgoing) main.postDelayed({ finish() }, OUTGOING_SHOW_MS)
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
        const val OUTGOING_SHOW_MS = 8_000L
        const val MAX_SHOW_MS = 90_000L
    }
}
