package lt.romeo.visualtimer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

object AlarmScheduler {
    const val EXTRA_TIMER_ID = "timer_id"
    const val EXTRA_LABEL = "timer_label"
    const val EXTRA_TOTAL = "timer_total"

    fun canExactAlarm(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    private fun pendingIntent(context: Context, timer: TimerItem): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "lt.romeo.visualtimer.ALARM_${timer.id}"
            putExtra(EXTRA_TIMER_ID, timer.id)
            putExtra(EXTRA_LABEL, timer.label)
        }
        return PendingIntent.getBroadcast(
            context, timer.id.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Schedules an exact alarm when allowed; falls back to inexact (may be late under Doze). */
    fun schedule(context: Context, timer: TimerItem): Boolean {
        if (timer.isPaused) return false
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, timer)
        return try {
            if (canExactAlarm(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endAtMillis, pi)
                true
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endAtMillis, pi)
                false
            }
        } catch (e: SecurityException) {
            // Exact-alarm permission revoked between check and call.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endAtMillis, pi)
            false
        }
    }

    fun cancel(context: Context, timer: TimerItem) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context, timer))
    }

    fun rescheduleAll(context: Context) {
        TimerStore.init(context)
        val now = System.currentTimeMillis()
        for (t in TimerStore.all()) {
            if (!t.isPaused && t.endAtMillis > now) schedule(context, t)
        }
        TimerNotifier.refresh(context)
    }
}
