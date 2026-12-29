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
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Foreground service started when a timer ends: looping alarm sound + vibration
 * until the user taps "Sustabdyti". Falls back to a plain notification if the
 * system refuses a background foreground-service start.
 */
class AlertService : Service() {
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val timerId = intent?.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, 0L) ?: 0L
        val label = intent?.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty()
        val notif = buildNotification(timerId, label)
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
        player?.stop()
        player?.release()
        player = null
        vibrator?.cancel()
        super.onDestroy()
    }

    private fun startSoundAndVibration() {
        // Release any previous player/vibration first: a second alert (e.g. two timers
        // ending together, or the boot loop) must not leave an orphan player looping
        // after "Sustabdyti" is pressed.
        try { player?.stop() } catch (_: Exception) { }
        player?.release()
        player = null
        try { vibrator?.cancel() } catch (_: Exception) { }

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
        } catch (e: Exception) { /* silent fallback: notification + vibration still happen */ }

        try {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val pattern = longArrayOf(0, 700, 400, 700, 400)
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } catch (e: Exception) { }
    }

    private fun buildNotification(timerId: Long, label: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Laikmačio pabaiga", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Pranešimas, kai pasibaigia laikmatis"
                setSound(null, null)
            }
        )
        val openIntent = PendingIntent.getActivity(
            this, timerId.toInt(),
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, (timerId + 100_000).toInt(),
            Intent(this, AlertService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (label.isBlank()) "Laikas baigėsi" else label)
            .setContentText("Laikmatis pasibaigė")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openIntent)
            .setAutoCancel(false)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Sustabdyti", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_STOP = "lt.romeo.visualtimer.STOP_ALERT"
        const val CHANNEL_ID = "timer_end"
        private const val NOTIF_ID = 4201

        fun stopIntent(context: Context): PendingIntent = PendingIntent.getService(
            context, 999_001,
            Intent(context, AlertService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
