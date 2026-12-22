package de.picsync.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat

/** Ready-made texts for "decline with message". */
object QuickReply {
    private const val KEY = "quick_replies"
    private const val KEY_DIRECT = "quick_reply_direct"
    const val MAX = 5
    val DEFAULTS = listOf(
        "Şu an müsait değilim, seni sonra arayacağım.",
        "Toplantıdayım, birazdan dönerim.",
        "Araba kullanıyorum, müsait olunca ararım.",
        "Şu an konuşamıyorum, mesaj yazar mısın?",
    )

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(context: Context): List<String> =
        prefs(context).getString(KEY, null)?.split('\n')?.filter { it.isNotBlank() } ?: DEFAULTS

    fun save(context: Context, texts: List<String>) = prefs(context).edit()
        .putString(KEY, texts.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.take(MAX).joinToString("\n"))
        .apply()

    /** Send right away (costs an SMS) instead of opening the messaging app with the text filled in. */
    fun isDirect(context: Context) = prefs(context).getBoolean(KEY_DIRECT, false) && hasPermission(context)
    fun setDirect(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_DIRECT, on).apply()

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    fun reply(context: Context, number: String, text: String) {
        if (text.isNotEmpty() && isDirect(context)) sendSms(context, number, text) else compose(context, number, text)
    }

    fun compose(context: Context, number: String, text: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, "Mesaj uygulaması açılamadı", Toast.LENGTH_LONG).show() }
    }

    @SuppressLint("MissingPermission")
    private fun sendSms(context: Context, number: String, text: String) {
        try {
            @Suppress("DEPRECATION")
            val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                SmsManager.getDefault()
            }
            val parts = sms.divideMessage(text)
            // Report once, for the last part.
            val result = PendingIntent.getBroadcast(
                context, 0, Intent(context, SmsResultReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val reports = ArrayList<PendingIntent?>(parts.size)
            parts.indices.forEach { reports += if (it == parts.lastIndex) result else null }
            sms.sendMultipartTextMessage(number, null, parts, reports, null)
        } catch (e: RuntimeException) {
            Log.w("PicSync", "sms failed", e)
            Toast.makeText(context, "Mesaj gönderilemedi", Toast.LENGTH_LONG).show()
        }
    }
}

class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = if (resultCode == Activity.RESULT_OK) "Mesaj gönderildi" else "Mesaj gönderilemedi"
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}
