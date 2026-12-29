package cn.railalert

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews

class RailAlertWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        RailAlertWidget.render(context, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        RailAlertWidget.render(context, manager, intArrayOf(appWidgetId))
    }
}

internal object RailAlertWidget {
    private const val PREFS = "rail_alert_widget"
    private const val UPDATED_AT = "updated_at"

    fun publish(context: Context, readout: Readout) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("train", readout.train)
            .putString("line", readout.line)
            .putString("eta", readout.eta)
            .putString("phase", readout.phase.caption)
            .putString("km", readout.km)
            .putString("speed", readout.speed)
            .putString("direction", readout.direction)
            .putLong(UPDATED_AT, System.currentTimeMillis())
            .apply()

        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, RailAlertWidgetProvider::class.java))
        if (ids.isNotEmpty()) render(context, manager, ids)
    }

    fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val data = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updateAt = data.getLong(UPDATED_AT, 0L)
        val tap = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        ids.forEach { id ->
            val options = manager.getAppWidgetOptions(id)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            val tall = height >= 200
            val full = width >= 100 && tall
            val layout = when {
                full -> R.layout.widget_rail_alert
                tall -> R.layout.widget_rail_alert_1x4
                else -> R.layout.widget_rail_alert_1x2
            }
            val views = RemoteViews(context.packageName, layout)
            views.setTextViewText(R.id.widgetTrain, data.text("train", "打开终端"))
            views.setTextViewText(R.id.widgetEta, data.text("eta", "--:--"))
            views.setTextViewText(R.id.widgetDirection, data.text("direction", "方向待定"))
            if (tall) views.setTextViewText(R.id.widgetLine, data.text("line", "等待当前线路"))
            if (full) {
                views.setTextViewText(R.id.widgetPhase, data.text("phase", "终端数据待同步"))
                views.setTextViewText(R.id.widgetKm, data.text("km", "--"))
                views.setTextViewText(R.id.widgetSpeed, data.text("speed", "--"))
                if (updateAt == 0L) {
                    views.setTextViewText(R.id.widgetFreshness, "点按打开终端")
                } else {
                    val age = (System.currentTimeMillis() - updateAt).coerceAtLeast(0L)
                    views.setChronometer(
                        R.id.widgetFreshness,
                        SystemClock.elapsedRealtime() - age,
                        "更新 %s",
                        true
                    )
                }
            }
            views.setOnClickPendingIntent(R.id.widgetRoot, tap)
            manager.updateAppWidget(id, views)
        }
    }

    private fun android.content.SharedPreferences.text(key: String, fallback: String): String =
        getString(key, null)?.takeIf(String::isNotBlank) ?: fallback
}
