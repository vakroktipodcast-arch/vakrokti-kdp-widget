package com.vakrokti.kdpwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class KdpWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val hours = KdpStore.getIntervalHours(context)
        KdpSyncWorker.schedulePeriodic(context, hours)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val current = KdpStore.load(context)
            if (current.authRequired) {
                val loginIntent = Intent(context, KdpLoginActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                context.startActivity(loginIntent)
            } else {
                KdpStore.setSyncing(context, syncing = true, status = "Syncing...")
                updateAllWidgets(context)
                KdpSyncWorker.enqueueImmediate(context)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.vakrokti.kdpwidget.ACTION_REFRESH"

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, KdpWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val snapshot = KdpStore.load(context)
            val views = RemoteViews(context.packageName, R.layout.widget_kdp_reports)

            // Header currency label
            views.setTextViewText(R.id.tv_col_royalties, "ROYALTIES (${snapshot.currency})")

            // Today row
            views.setTextViewText(R.id.tv_today_royalties, snapshot.today.royalties)
            views.setTextViewText(R.id.tv_today_orders, snapshot.today.orders)
            views.setTextViewText(R.id.tv_today_kenp, snapshot.today.kenp)

            // Yesterday row
            views.setTextViewText(R.id.tv_yesterday_royalties, snapshot.yesterday.royalties)
            views.setTextViewText(R.id.tv_yesterday_orders, snapshot.yesterday.orders)
            views.setTextViewText(R.id.tv_yesterday_kenp, snapshot.yesterday.kenp)

            // This month row
            views.setTextViewText(R.id.tv_month_royalties, snapshot.thisMonth.royalties)
            views.setTextViewText(R.id.tv_month_orders, snapshot.thisMonth.orders)
            views.setTextViewText(R.id.tv_month_kenp, snapshot.thisMonth.kenp)

            // Footer status
            val footer = when {
                snapshot.isSyncing -> "Syncing..."
                snapshot.authRequired -> snapshot.statusMessage
                else -> snapshot.formattedUpdatedTime()
            }
            views.setTextViewText(R.id.tv_widget_status, footer)

            // Refresh button pending intent
            val refreshIntent = Intent(context, KdpWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                1001,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_refresh, refreshPending)

            // Tapping the body opens login if expired, otherwise MainActivity
            val openTarget = if (snapshot.authRequired) {
                KdpLoginActivity::class.java
            } else {
                MainActivity::class.java
            }
            val openIntent = Intent(context, openTarget).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                1002,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_body_container, openPending)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
