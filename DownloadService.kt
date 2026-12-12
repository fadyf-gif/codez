package com.yuta4k.companion.dl

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.*

/** Keeps the process alive while transfers run; stops itself when the queue is empty. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ch = "downloads"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(ch, "Downloads", NotificationManager.IMPORTANCE_LOW))
        fun notif(n: Int) = NotificationCompat.Builder(this, ch)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Yuta4K Downloads")
            .setContentText(if (n > 0) "$n download(s) in progress" else "Finishing…")
            .setOngoing(true).build()
        ServiceCompat.startForeground(this, 1, notif(Engine.active.value),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        scope.launch {
            Engine.active.collect { n ->
                nm.notify(1, notif(n))
                if (n == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel() }
}
