package lt.romeo.visualtimer

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews

/** Home-screen widget: disc + remaining time of the next timer. */
class TimerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        TimerStore.init(context)
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
    }

    companion object {
        fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_timer)
            val timer = TimerNotifier.nextTimer()
            if (timer == null) {
                views.setViewVisibility(R.id.widget_label, android.view.View.GONE)
                views.setTextViewText(R.id.widget_remaining, "Nėra aktyvių")
                views.setTextViewText(R.id.widget_target, "Paspausk, kad sukurtum")
                views.setImageViewBitmap(
                    R.id.widget_disc,
                    WidgetRender.pieBitmap(0f, paused = true),
                )
            } else {
                val now = System.currentTimeMillis()
                if (timer.label.isBlank()) {
                    views.setViewVisibility(R.id.widget_label, android.view.View.GONE)
                } else {
                    views.setViewVisibility(R.id.widget_label, android.view.View.VISIBLE)
                    views.setTextViewText(R.id.widget_label, timer.label)
                }
                val remainingText = TimeCalc.formatRemaining(timer.remainingAt(now)) +
                    if (timer.isPaused) " ⏸" else ""
                views.setTextViewText(R.id.widget_remaining, remainingText)
                views.setTextViewTextSize(
                    R.id.widget_remaining,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                    when {
                        remainingText.length > 18 -> 13f
                        remainingText.length > 13 -> 16f
                        else -> 20f
                    },
                )
                views.setTextViewText(
                    R.id.widget_target,
                    buildString {
                        if (timer.isPaused) append("Pristabdyta")
                        else append("Tikslas: ").append(TimeCalc.formatTarget(timer.endAtMillis, now))
                        val others = TimerStore.all().count { it.id != timer.id && !it.isPaused }
                        if (others > 0) append("  • +$others")
                    },
                )
                views.setImageViewBitmap(
                    R.id.widget_disc,
                    WidgetRender.pieBitmap(timer.fractionAt(now), paused = timer.isPaused),
                )
            }
            val openIntent = PendingIntent.getActivity(
                context, 8_001,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)
            return views
        }
    }
}

object WidgetUpdater {
    fun updateAll(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, TimerWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                manager.updateAppWidget(id, TimerWidgetProvider.buildViews(context))
            }
        } catch (e: Exception) { /* widget not placed yet */ }
    }
}

/** Draws the small disc (bitmap, because RemoteViews cannot draw shapes). */
object WidgetRender {
    fun pieBitmap(fraction: Float, paused: Boolean): Bitmap {
        val size = 240
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF232C3C.toInt() }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (paused) 0xFF8A94A6.toInt() else 0xFFE5484D.toInt()
        }
        val center = size / 2f
        val radius = size / 2f - 8f
        canvas.drawCircle(center, center, radius, track)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) {
            val rect = RectF(center - radius, center - radius, center + radius, center + radius)
            canvas.drawArc(rect, -90f, 360f * f, true, fill)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = fill.color
        }
        canvas.drawCircle(center, center, radius, stroke)
        return bmp
    }
}
