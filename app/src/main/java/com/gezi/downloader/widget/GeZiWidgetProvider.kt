package com.gezi.downloader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.gezi.downloader.MainActivity
import com.gezi.downloader.R
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.download.TaskStore

class GeZiWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        fun refreshAll(context: Context) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context) ?: return
                val ids = mgr.getAppWidgetIds(ComponentName(context, GeZiWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) updateAll(context, mgr, ids)
            }
        }

        private fun updateAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val snapshots = runCatching { TaskStore.loadAll() }.getOrDefault(emptyList())
            val running = snapshots.count { it.state == DownloadState.Running }
            val paused = snapshots.count { it.state == DownloadState.Paused }
            val completed = snapshots.count { it.state == DownloadState.Completed }
            val stat = if (snapshots.isEmpty()) {
                "暂无任务，点此开始下载"
            } else {
                "运行中 $running · 暂停 $paused · 已完成 $completed"
            }
            val pi = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_gezi)
                views.setTextViewText(R.id.widget_title, "鸽子下载")
                views.setTextViewText(R.id.widget_stat, stat)
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                mgr.updateAppWidget(id, views)
            }
        }
    }
}
