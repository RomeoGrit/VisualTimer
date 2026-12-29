package lt.romeo.visualtimer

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
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service keeping an ongoing notification for the next timer:
 * remaining time, target and a progress bar, updated while the timer runs.
 */
class ActiveTimerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TimerStore.init(this)
        when (intent?.action) {
            TimerNotifier.ACTION_PAUSE -> nextTimer()?.let { t ->
                if (!t.isPaused) {
                    AlarmScheduler.cancel(this, t)
                    TimerStore.upsert(
                        this,
                        t.copy(pausedRemainingMillis = t.remainingAt(System.currentTimeMillis()))
                    )
                }
            }
            TimerNotifier.ACTION_RESUME -> nextTimer()?.let { t ->
                val rem = t.pausedRemainingMillis
                if (rem != null) {
                    val resumed = t.copy(
                        endAtMillis = System.currentTimeMillis() + rem,
                        pausedRemainingMillis = null,
                    )
                    TimerStore.upsert(this, resumed)
                    AlarmScheduler.schedule(this, resumed)
                }
            }
            TimerNotifier.ACTION_CANCEL -> nextTimer()?.let { t ->
                AlarmScheduler.cancel(this, t)
                TimerStore.remove(this, t.id)
            }
        }
        val next = nextTimer()
        if (next == null) {
            // Started via startForegroundService(): must call startForeground() before
            // stopping, or the system throws ForegroundServiceDidNotStartInTimeException.
            val minimal = minimalNotification()
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        TimerNotifier.NOTIF_ID, minimal,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                } else {
                    startForeground(TimerNotifier.NOTIF_ID, minimal)
                }
            } catch (_: Exception) { }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val notif = TimerNotifier.buildNotification(this, next)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    TimerNotifier.NOTIF_ID, notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(TimerNotifier.NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            getSystemService(NotificationManager::class.java)?.notify(TimerNotifier.NOTIF_ID, notif)
        }
        if (loopJob == null) {
            loopJob = scope.launch {
                while (isActive) {
                    val t = nextTimer() ?: break
                    getSystemService(NotificationManager::class.java)
                        ?.notify(TimerNotifier.NOTIF_ID, TimerNotifier.buildNotification(this@ActiveTimerService, t))
                    WidgetUpdater.updateAll(this@ActiveTimerService)
                    val remSec = t.remainingAt(System.currentTimeMillis()) / 1000
                    delay(if (remSec < 3600) 1_000 else if (remSec < 86_400) 10_000 else 60_000)
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        loopJob?.cancel()
        super.onDestroy()
    }

    private fun minimalNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(TimerNotifier.CHANNEL_ID, "Aktyvus laikmatis", NotificationManager.IMPORTANCE_LOW)
                .apply { setSound(null, null); enableVibration(false) }
        )
        return NotificationCompat.Builder(this, TimerNotifier.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Laikmatis")
            .setContentText("—")
            .setOngoing(true)
            .build()
    }

    private fun nextTimer(): TimerItem? {
        val now = System.currentTimeMillis()
        val all = TimerStore.all()
        return all.firstOrNull { !it.isPaused && it.endAtMillis > now }
            ?: all.firstOrNull { it.isPaused }
    }
}

object TimerNotifier {
    const val NOTIF_ID = 4202
    const val CHANNEL_ID = "timer_active"
    const val ACTION_PAUSE = "lt.romeo.visualtimer.ACTIVE_PAUSE"
    const val ACTION_RESUME = "lt.romeo.visualtimer.ACTIVE_RESUME"
    const val ACTION_CANCEL = "lt.romeo.visualtimer.ACTIVE_CANCEL"

    /** Next timer to show: earliest running, else earliest paused. */
    fun nextTimer(): TimerItem? {
        val now = System.currentTimeMillis()
        val all = TimerStore.all()
        return all.firstOrNull { !it.isPaused && it.endAtMillis > now }
            ?: all.firstOrNull { it.isPaused }
    }

    /** Call after every timer change: starts/updates the FGS notification, or stops it. */
    fun refresh(context: Context) {
        TimerStore.init(context)
        WidgetUpdater.updateAll(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nextTimer() == null) {
            context.stopService(Intent(context, ActiveTimerService::class.java))
            nm.cancel(NOTIF_ID)
            return
        }
        val intent = Intent(context, ActiveTimerService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            // Background start refused: post the same ongoing notification plainly.
            nextTimer()?.let { nm.notify(NOTIF_ID, buildNotification(context, it)) }
        }
    }

    fun buildNotification(context: Context, timer: TimerItem): Notification {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Aktyvus laikmatis", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Rodomas vykstantis laikmatis"
                setSound(null, null)
                enableVibration(false)
            }
        )
        val now = System.currentTimeMillis()
        val remaining = timer.remainingAt(now)
        val hasLabel = timer.label.isNotBlank()
        val title = if (hasLabel) timer.label else "Liko ${TimeCalc.formatRemaining(remaining)}"
        val text = if (timer.isPaused) {
            if (hasLabel) "Pristabdyta • liko ${TimeCalc.formatRemaining(remaining)}" else "Pristabdyta"
        } else if (hasLabel) {
            "Liko ${TimeCalc.formatRemaining(remaining)}\nTikslas: ${TimeCalc.formatTarget(timer.endAtMillis, now)}"
        } else {
            "Tikslas: ${TimeCalc.formatTarget(timer.endAtMillis, now)}"
        }
        val openIntent = PendingIntent.getActivity(
            context, 7_001,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun serviceIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
            context, code,
            Intent(context, ActiveTimerService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openIntent)
            .apply {
                val totalSec = (timer.totalMillis / 1000).toInt()
                if (totalSec > 0) {
                    setProgress(totalSec, (remaining / 1000).toInt().coerceAtMost(totalSec), false)
                }
            }
            .addAction(
                if (timer.isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (timer.isPaused) "Tęsti" else "Pauzė",
                serviceIntent(if (timer.isPaused) ACTION_RESUME else ACTION_PAUSE, 7_002),
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel, "Atšaukti",
                serviceIntent(ACTION_CANCEL, 7_003),
            )
            .build()
    }
}
