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
        val timer = TimerStore.byId(id)
        if (timer != null) TimerStore.remove(context, id)
        // Even if the stored entry is gone, the alarm must still alert the user.
        val label = timer?.label ?: intent.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty()
        fireAlert(context, id, label, timer?.totalMillis ?: 0L)
        TimerNotifier.refresh(context)
    }

    companion object {
        fun fireAlert(context: Context, id: Long, label: String, totalMillis: Long = 0L) {
            val svc = Intent(context, AlertService::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_TIMER_ID, id)
                putExtra(AlarmScheduler.EXTRA_LABEL, label)
                putExtra(AlarmScheduler.EXTRA_TOTAL, totalMillis)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svc)
                } else {
                    context.startService(svc)
                }
            } catch (e: Exception) {
                try { context.startService(svc) } catch (_: Exception) { }
            }
        }
    }
}

/** After reboot / app update, re-arm alarms; timers that expired while off fire immediately. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AlarmScheduler.rescheduleAll(context)
            TimerStore.init(context)
            val now = System.currentTimeMillis()
            for (t in TimerStore.all().filter { !it.isPaused && it.endAtMillis <= now }) {
                TimerStore.remove(context, t.id)
                AlarmReceiver.fireAlert(context, t.id, t.label, t.totalMillis)
            }
            WidgetUpdater.updateAll(context)
        }
    }
}
