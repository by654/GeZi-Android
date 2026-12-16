package com.gezi.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

class DownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                AppContext.downloadManager.pauseAllActive()
                return START_NOT_STICKY
            }
            ACTION_RESUME_ALL -> {
                AppContext.downloadManager.resumeAllInactive()
                return START_NOT_STICKY
            }
        }
        createChannel()
        val rawText = intent?.getStringExtra("text") ?: "正在后台下载…"
        val notification = build(this, rawText, intent?.getStringExtra("title"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFY_ID, notification)
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "下载任务", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "gezi_download"
        private const val NOTIFY_ID = 1001
        private const val ACTION_PAUSE_ALL = "com.gezi.downloader.action.PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "com.gezi.downloader.action.RESUME_ALL"

        @Volatile
        private var lastNotifyAt = 0L

        private fun build(context: Context, rawText: String, rawTitle: String? = null): Notification {
            val masked = AppContext.settingsStore.maskNotification
            val title = if (masked) "鸽子下载" else (rawTitle ?: "鸽子下载")
            val text = if (masked) "后台下载中…" else rawText
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            val openApp = PendingIntent.getActivity(
                context, 20,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return builder
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentIntent(openApp)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .addAction(
                    0, "暂停全部",
                    PendingIntent.getService(
                        context, 21,
                        Intent(context, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .addAction(
                    0, "继续全部",
                    PendingIntent.getService(
                        context, 22,
                        Intent(context, DownloadService::class.java).setAction(ACTION_RESUME_ALL),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()
        }

        fun start(context: Context, text: String) {
            val intent = Intent(context, DownloadService::class.java).putExtra("text", text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun update(context: Context, text: String) {
            val now = System.currentTimeMillis()
            if (now - lastNotifyAt < 900L) return
            lastNotifyAt = now
            try {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    manager.getNotificationChannel(CHANNEL_ID) == null
                ) {
                    return
                }
                manager.notify(NOTIFY_ID, build(context, text))
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DownloadService::class.java))
        }
    }
}
