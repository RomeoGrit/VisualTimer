package lt.romeo.visualtimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One currently ringing (finished) timer. */
data class RingingAlert(
    val id: Long,
    val label: String,
    val totalMillis: Long,
    val startedAtMillis: Long,
)

/** Single source of truth for "something is ringing right now" (UI banner + alarm screen). */
object AlertState {
    private val _alerts = MutableStateFlow<List<RingingAlert>>(emptyList())
    val alerts: StateFlow<List<RingingAlert>> = _alerts.asStateFlow()

    val current: RingingAlert? get() = _alerts.value.lastOrNull()
    val isRinging: Boolean get() = _alerts.value.isNotEmpty()

    fun add(alert: RingingAlert) {
        _alerts.value = _alerts.value.filterNot { it.id == alert.id } + alert
    }

    fun remove(id: Long) {
        _alerts.value = _alerts.value.filterNot { it.id == id }
    }

    fun clear() {
        _alerts.value = emptyList()
    }
}

/**
 * Foreground service started when a timer ends: looping alarm sound + finite,
 * service-driven vibration pulses until the user stops/snoozes it, the volume
 * keys are pressed on the alarm screen, or 5 minutes pass without a reaction.
 * Nothing here relies on an infinitely repeating system vibration, and the
 * service always disappears from notifications when it stops.
 */
class AlertService : Service() {
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())

    private val vibrationPulse = object : Runnable {
        override fun run() {
            if (!AlertState.isRinging) return
            try {
                val pattern = longArrayOf(0, 700, 400, 700, 400)
                // Finite (repeat = -1): if this service dies, the vibration dies with it.
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } catch (_: Exception) { }
            handler.postDelayed(this, 2_200L)
        }
    }

    private val autoStop = Runnable {
        AlertState.clear()
        cleanupAudio()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                AlertState.clear()
                handler.removeCallbacks(autoStop)
                cleanupAudio()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
                val label = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty()
                if (id >= 0) {
                    AlertState.remove(id)
                    scheduleSnooze(label)
                }
                if (!AlertState.isRinging) {
                    handler.removeCallbacks(autoStop)
                    cleanupAudio()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Other timers are still ringing: restart sound for them below.
            }
            else -> {
                val id = intent?.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, 0L) ?: 0L
                val label = intent?.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty()
                val total = intent?.getLongExtra(AlarmScheduler.EXTRA_TOTAL, 0L) ?: 0L
                val first = !AlertState.isRinging
                AlertState.add(RingingAlert(id, label, total, System.currentTimeMillis()))
                if (first) {
                    handler.removeCallbacks(autoStop)
                    handler.postDelayed(autoStop, AUTO_STOP_MS)
                }
            }
        }

        val alert = AlertState.current ?: run {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val notif = buildNotification(alert)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, notif)
        }
        startSoundAndVibration()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        cleanupAudio()
        AlertState.clear()
        super.onDestroy()
    }

    private fun cleanupAudio() {
        handler.removeCallbacks(vibrationPulse)
        try { player?.stop() } catch (_: Exception) { }
        player?.release()
        player = null
        try { vibrator?.cancel() } catch (_: Exception) { }
    }

    private fun scheduleSnooze(label: String) {
        val now = System.currentTimeMillis()
        val snoozed = TimerItem(
            id = now * 1000 + (0..999).random(),
            label = label,
            endAtMillis = now + SNOOZE_MS,
            totalMillis = SNOOZE_MS,
            createdAtMillis = now,
        )
        TimerStore.upsert(this, snoozed)
        AlarmScheduler.schedule(this, snoozed)
        TimerNotifier.refresh(this)
    }

    private fun startSoundAndVibration() {
        cleanupAudio()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlertService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) { /* silent fallback: vibration + screen still happen */ }

        try {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            handler.post(vibrationPulse)
        } catch (e: Exception) { }
    }

    private fun buildNotification(alert: RingingAlert): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Laikmačio pabaiga", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Pranešimas, kai pasibaigia laikmatis"
                setSound(null, null)
            }
        )
        fun activityIntent(code: Int): PendingIntent = PendingIntent.getActivity(
            this, code,
            Intent(this, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(AlarmScheduler.EXTRA_TIMER_ID, alert.id)
                .putExtra(AlarmScheduler.EXTRA_LABEL, alert.label),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, (alert.id + 200_000).toInt(),
            Intent(this, AlertService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val snoozeIntent = PendingIntent.getService(
            this, (alert.id + 300_000).toInt(),
            Intent(this, AlertService::class.java).setAction(ACTION_SNOOZE).apply {
                putExtra(AlarmScheduler.EXTRA_TIMER_ID, alert.id)
                putExtra(AlarmScheduler.EXTRA_LABEL, alert.label)
                putExtra(AlarmScheduler.EXTRA_TOTAL, alert.totalMillis)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (alert.label.isBlank()) "Laikas baigėsi" else alert.label)
            .setContentText("Laikmatis pasibaigė")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(activityIntent(alert.id.toInt()))
            .setFullScreenIntent(activityIntent(alert.id.toInt() + 50_000), true)
            .setAutoCancel(false)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Sustabdyti", stopIntent)
            .addAction(android.R.drawable.ic_lock_idle_alarm, "Atidėti 5 min", snoozeIntent)
            .build()
    }

    companion object {
        const val ACTION_STOP = "lt.romeo.visualtimer.STOP_ALERT"
        const val ACTION_SNOOZE = "lt.romeo.visualtimer.SNOOZE_ALERT"
        const val CHANNEL_ID = "timer_end"
        private const val NOTIF_ID = 4201
        const val SNOOZE_MS = 5 * 60_000L
        private const val AUTO_STOP_MS = 5 * 60_000L

        fun stopAll(context: Context) {
            context.startService(Intent(context, AlertService::class.java).setAction(ACTION_STOP))
        }

        fun snooze(context: Context, alert: RingingAlert) {
            context.startService(
                Intent(context, AlertService::class.java).setAction(ACTION_SNOOZE).apply {
                    putExtra(AlarmScheduler.EXTRA_TIMER_ID, alert.id)
                    putExtra(AlarmScheduler.EXTRA_LABEL, alert.label)
                    putExtra(AlarmScheduler.EXTRA_TOTAL, alert.totalMillis)
                }
            )
        }

        /** Kept for compatibility with the earlier notification-stop helper. */
        fun stopIntent(context: Context): PendingIntent = PendingIntent.getService(
            context, 999_001,
            Intent(context, AlertService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
