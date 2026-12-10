package dev.kalane.maganghub

import android.app.Service
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator

class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private val stopRunnable = Runnable { stopSelf() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP, ACTION_SNOOZE -> stopSelf()
            ACTION_OPEN -> {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                stopSelf()
            }
            ACTION_TEST_ALARM -> {
                if (intent.getBooleanExtra(EXTRA_TEST, false)) {
                    startAlarm(intent.getStringExtra(EXTRA_MESSAGE))
                } else {
                    stopSelf()
                }
            }
            ACTION_START -> {
                synchronized(SessionVault.SESSION_LOCK) {
                    val state = AppState(this)
                    val clock = state.serverClock()
                    val minute = clock?.optInt("minute_of_day", -1) ?: -1
                    if (state.enabled && state.alarmEnabled && minute in 1409..1438 &&
                        state.dismissedDate != state.today() && !state.evaluate().optBoolean("cancel_today")) startAlarm(null)
                    else stopSelf()
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAlarm(testMessage: String?) {
        try {
            val notification = Notifications(this).buildAlarmNotification(testMessage?.take(MAX_MESSAGE_LENGTH))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            ringtone?.stop()
            val channel = getSystemService(android.app.NotificationManager::class.java).getNotificationChannel("attendance_alarm")
            val audible = channel != null && channel.importance != android.app.NotificationManager.IMPORTANCE_NONE && channel.sound != null
            if (audible) {
                ringtone = RingtoneManager.getRingtone(this, channel.sound)
                ringtone?.audioAttributes = android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                if (Build.VERSION.SDK_INT >= 28) ringtone?.isLooping = true
                ringtone?.play()
            }
            vibrator = if (channel?.shouldVibrate() == true && channel.importance != android.app.NotificationManager.IMPORTANCE_NONE)
                getSystemService(VIBRATOR_SERVICE) as? Vibrator else null
            vibrator?.let {
                if (it.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        it.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 500L, 500L), 0))
                    } else {
                        @Suppress("DEPRECATION")
                        it.vibrate(longArrayOf(0L, 500L, 500L), 0)
                    }
                }
            }
            handler.removeCallbacks(stopRunnable)
            handler.postDelayed(stopRunnable, MAX_DURATION_MS)
        } catch (_: Exception) {
            Notifications(this).showAlarmFallback()
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(stopRunnable)
        ringtone?.stop()
        ringtone = null
        vibrator?.cancel()
        vibrator = null
        stopForeground(true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "dev.kalane.maganghub.ALARM_SERVICE_START"
        const val ACTION_STOP = "dev.kalane.maganghub.ALARM_SERVICE_STOP"
        const val ACTION_SNOOZE = "dev.kalane.maganghub.ALARM_SERVICE_SNOOZE"
        const val ACTION_OPEN = "dev.kalane.maganghub.ALARM_SERVICE_OPEN"
        const val ACTION_TEST_ALARM = "dev.kalane.maganghub.TEST_ALARM"
        const val EXTRA_TEST = "test"
        const val EXTRA_MESSAGE = "message"
        private const val NOTIFICATION_ID = 2002
        private const val MAX_DURATION_MS = 60_000L
        private const val MAX_MESSAGE_LENGTH = 256
    }
}
