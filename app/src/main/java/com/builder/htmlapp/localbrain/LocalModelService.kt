package com.builder.htmlapp.localbrain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.StatFs
import java.io.File

/** In-memory download state shared by the service and the JS bridge. Holds no token. */
object LocalModelState {
    @Volatile var state: String = "idle"      // idle | downloading | done | failed | cancelled
    @Volatile var bytes: Long = 0L
    @Volatile var total: Long = GemmaSource.SIZE_BYTES
    @Volatile var error: String = ""
    @Volatile var cancel: Boolean = false
    /** Token lives here only while a download runs. Never persisted, never logged. */
    @Volatile internal var token: String? = null

    fun modelFile(ctx: Context): File = File(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "models"), GemmaSource.FILE)
    fun freeBytes(ctx: Context): Long = try {
        val dir = (ctx.getExternalFilesDir(null) ?: ctx.filesDir)
        StatFs(dir.absolutePath).availableBytes
    } catch (e: Throwable) { -1L }
}

/**
 * Foreground service (dataSync) that runs LocalModelDownloader. The token comes from LocalModelState, not from the
 * Intent, so it is never in an intent extra.
 */
class LocalModelService : Service() {
    companion object {
        const val CHANNEL = "nova_local_model"
        const val NOTIF_ID = 4107
        const val ACTION_START = "com.builder.htmlapp.localbrain.START"
        @Volatile private var running = false
        fun isRunning() = running
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_NOT_STICKY
        val token = LocalModelState.token
        if (token == null) { stopSelf(); return START_NOT_STICKY }
        running = true
        startFg(0)
        Thread({
            val st = LocalModelState
            st.state = "downloading"; st.error = ""; st.cancel = false
            val dest = st.modelFile(this)
            val d = LocalModelDownloader()
            val r = d.download(token, dest, { st.freeBytes(this) }, { st.cancel }) { b, t ->
                st.bytes = b; st.total = t
                notify(if (t > 0) (b * 100 / t).toInt() else 0)
            }
            st.token = null
            when (r) {
                is DlResult.Done -> { st.state = "done"; st.bytes = st.total }
                is DlResult.Refused -> { st.state = "failed"; st.error = r.code }
                is DlResult.Failed -> { st.state = "failed"; st.error = r.code }
                is DlResult.Cancelled -> { st.state = "cancelled" }
            }
            running = false
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
            stopSelf()
        }, "nova-model-dl").start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // If the system kills us mid-download the .part file stays; JS starts again and Range resumes.
        LocalModelState.token = null
        running = false
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Local model", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun build(pct: Int): Notification {
        ensureChannel()
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Nova: local model")
            .setContentText("$pct%")
            .setOngoing(true)
            .setProgress(100, pct, pct == 0)
            .build()
    }

    private fun startFg(pct: Int) {
        val n = build(pct)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIF_ID, n)
    }

    private fun notify(pct: Int) {
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, build(pct)) } catch (_: Throwable) {}
    }
}
