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
import android.view.View
import android.widget.RemoteViews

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
        val pct = intent?.getIntExtra("pct", -1) ?: -1
        val notification = build(this, rawText, pct, intent?.getStringExtra("title"))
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
                    NotificationChannel(CHANNEL_ID, "下载进度", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "显示下载进度与快捷操作"
                        setShowBadge(false)
                    }
                )
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "gezi_download_v2"
        private const val NOTIFY_ID = 1001
        private const val ACTION_PAUSE_ALL = "com.gezi.downloader.action.PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "com.gezi.downloader.action.RESUME_ALL"

        @Volatile
        private var lastNotifyAt = 0L

        private fun build(context: Context, rawText: String, pct: Int, rawTitle: String? = null): Notification {
            val masked = AppContext.settingsStore.maskNotification
            val title = if (masked) "鸽子下载" else (rawTitle ?: "鸽子下载")
            val text = if (masked) "后台下载中…" else rawText
            val views = RemoteViews(context.packageName, R.layout.notification_download)
            views.setTextViewText(R.id.notif_title, title)
            views.setTextViewText(R.id.notif_summary, text)
            if (pct in 0..100) {
                views.setViewVisibility(R.id.notif_progress, View.VISIBLE)
                views.setProgressBar(R.id.notif_progress, 100, pct, false)
                views.setTextViewText(R.id.notif_percent, "$pct%")
            } else {
                views.setViewVisibility(R.id.notif_progress, View.GONE)
                views.setTextViewText(R.id.notif_percent, "下载中")
            }
            val openApp = PendingIntent.getActivity(
                context, 20,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val pauseIntent = PendingIntent.getService(
                context, 21,
                Intent(context, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val resumeIntent = PendingIntent.getService(
                context, 22,
                Intent(context, DownloadService::class.java).setAction(ACTION_RESUME_ALL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.notif_open, openApp)
            views.setOnClickPendingIntent(R.id.notif_pause, pauseIntent)
            views.setOnClickPendingIntent(R.id.notif_resume, resumeIntent)
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            return builder
                .setSmallIcon(R.drawable.ic_stat_gezi)
                .setContentTitle(title)
                .setContentText(text)
                .setCustomContentView(views)
                .setCustomBigContentView(views)
                .setContentIntent(openApp)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setVisibility(if (masked) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PUBLIC)
                .build()
        }

        fun start(context: Context, text: String, pct: Int = -1) {
            val intent = Intent(context, DownloadService::class.java)
                .putExtra("text", text)
                .putExtra("pct", pct)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun update(context: Context, text: String, pct: Int = -1) {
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
                manager.notify(NOTIFY_ID, build(context, text, pct))
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DownloadService::class.java))
        }
    }
}
