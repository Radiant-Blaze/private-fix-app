package com.privatefix.app.core.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import android.widget.RemoteViews
import com.privatefix.app.MainActivity
import com.privatefix.app.R
import com.privatefix.app.core.utils.formatBytes

class StorageWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> manager.updateAppWidget(id, build(context)) }
    }

    companion object {
        private fun build(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_storage)
            val space = runCatching { StatFs(Environment.getDataDirectory().absolutePath) }.getOrNull()
            val free = space?.availableBytes
            val total = space?.totalBytes
            views.setTextViewText(R.id.widget_storage_free, free?.let(::formatBytes) ?: "--")
            views.setTextViewText(
                R.id.widget_storage_detail,
                if (free != null && total != null && total > 0) {
                    "${formatBytes(total)} total · tap for Storage Care"
                } else {
                    "Storage unavailable"
                },
            )
            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra("shortcut_destination", "storage_care")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_storage_free,
                PendingIntent.getActivity(
                    context,
                    1,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            return views
        }
    }
}
