package lt.romeo.visualtimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Fired by AlarmManager at the timer's absolute end time. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
        if (id < 0) return
        TimerStore.init(context)
        val timer = TimerStore.byId(id) ?: return
        TimerStore.remove(context, id)
        TimerNotifier.refresh(context)

        val svc = Intent(context, AlertService::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_TIMER_ID, id)
            putExtra(AlarmScheduler.EXTRA_LABEL, timer.label)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc)
            } else {
                context.startService(svc)
            }
        } catch (e: Exception) {
            // Background start refused: AlertService would post the notification
            // itself, so as a fallback start it plainly in try/catch as well.
            try { context.startService(svc) } catch (_: Exception) { }
        }
    }
}

/** After reboot / app update, re-arm alarms for timers still in the future. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AlarmScheduler.rescheduleAll(context)
        }
    }
}
