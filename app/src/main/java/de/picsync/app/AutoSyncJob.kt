package de.picsync.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import de.picsync.app.WhatsAppSession.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Settings and dates of the monthly update. */
object AutoSync {
    private const val KEY_ENABLED = "auto_sync"
    private const val KEY_LAST = "auto_sync_last"
    private const val KEY_SEEN = "auto_sync_seen"
    private const val JOB_ID = 10
    val PERIOD: Long = TimeUnit.DAYS.toMillis(30)

    /** WhatsApp drops linked devices that stay away for weeks, so say hello in between. */
    val HELLO: Long = TimeUnit.DAYS.toMillis(7)

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)
    fun last(context: Context) = prefs(context).getLong(KEY_LAST, 0)
    fun markDone(context: Context) = prefs(context).edit { putLong(KEY_LAST, System.currentTimeMillis()) }
    fun seen(context: Context) = prefs(context).getLong(KEY_SEEN, 0)
    fun markSeen(context: Context) = prefs(context).edit { putLong(KEY_SEEN, System.currentTimeMillis()) }

    /** A clock that was set back counts as due, otherwise it might never run again. */
    fun due(since: Long, now: Long, period: Long) = now - since >= period || now < since

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, on) }
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!on) return jobs.cancel(JOB_ID)
        jobs.schedule(
            // Checks daily whether a month has passed: a single monthly job would be lost too easily.
            JobInfo.Builder(JOB_ID, ComponentName(context, AutoSyncJob::class.java))
                .setPeriodic(TimeUnit.DAYS.toMillis(1))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true)
                .build(),
        )
    }
}

class AutoSyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        val now = System.currentTimeMillis()
        val full = AutoSync.due(AutoSync.last(this), now, AutoSync.PERIOD)
        if (!AutoSync.isEnabled(this) || !full && !AutoSync.due(AutoSync.seen(this), now, AutoSync.HELLO)) return false
        scope.launch {
            val again = try {
                run(full)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PicSync", "auto sync failed", e)
                true
            }
            jobFinished(params, again)
        }
        return true
    }

    /** Android ends jobs after about ten minutes; finished contacts are remembered and skipped next time. */
    override fun onStopJob(params: JobParameters): Boolean {
        scope.cancel()
        return true
    }

    /** Returns true if it should be tried again soon. */
    private suspend fun run(full: Boolean): Boolean {
        val app = application as PicSyncApp
        if (app.session.status.value is Status.Error) app.session.reconnect()
        val status = withTimeoutOrNull(60_000) {
            app.session.status.first { it == Status.Connected || it == Status.NotPaired }
        } ?: return true
        if (status == Status.NotPaired) {
            if (full && AutoSync.due(AutoSync.seen(this), System.currentTimeMillis(), AutoSync.PERIOD)) {
                notify("WhatsApp bağlantısı kopmuş. Fotoğrafların güncellenmesi için yeniden bağla.")
                AutoSync.markSeen(this)
            }
            return false
        }
        if (!full) {
            delay(15_000)
            AutoSync.markSeen(this)
            return false
        }
        val updated = app.sync.autoUpdate() ?: return true
        AutoSync.markDone(this)
        AutoSync.markSeen(this)
        if (updated > 0) notify("$updated kişinin fotoğrafı güncellendi.")
        return false
    }

    private fun notify(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("auto", "Aylık güncelleme", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            3,
            NotificationCompat.Builder(this, "auto")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Rehber Foto")
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }
}
