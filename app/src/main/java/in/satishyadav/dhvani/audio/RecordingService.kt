package `in`.satishyadav.dhvani.audio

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
import androidx.core.app.ServiceCompat
import `in`.satishyadav.dhvani.MainActivity
import `in`.satishyadav.dhvani.R
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Foreground service keeping microphone capture active across screen lock and app switches.
 */
class RecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = DhvaniAppGraph.recorderEngine(applicationContext)

        when (intent?.action) {
            ACTION_START -> {
                val sampleRate = intent.getIntExtra(EXTRA_SAMPLE_RATE, 44100)
                val bitrate = intent.getIntExtra(EXTRA_BITRATE, 192)
                val channels = intent.getIntExtra(EXTRA_CHANNELS, 1)
                val quality = intent.getIntExtra(EXTRA_QUALITY, 2)
                val settings = RecorderSettings(
                    sampleRate = sampleRate,
                    bitrateKbps = bitrate,
                    channels = channels,
                    lameQuality = quality
                )
                promoteToForeground("Recording MP3…", isPaused = false)
                val started = engine.startRecording(settings)
                if (started) {
                    observeEngineForNotification(engine)
                } else {
                    stopForegroundAndSelf()
                }
            }
            ACTION_PAUSE -> {
                engine.pauseRecording()
                updateNotification("Recording paused", isPaused = true)
            }
            ACTION_RESUME -> {
                engine.resumeRecording()
                updateNotification("Recording MP3…", isPaused = false)
            }
            ACTION_STOP -> {
                engine.stopAndSave()
                stopForegroundAndSelf()
            }
            ACTION_DISCARD -> {
                engine.discardRecording()
                stopForegroundAndSelf()
            }
        }

        return START_NOT_STICKY
    }

    private fun observeEngineForNotification(engine: AudioRecorderEngine) {
        statusJob?.cancel()
        statusJob = serviceScope.launch {
            engine.liveStatus.collectLatest { status ->
                when (status.state) {
                    RecorderState.IDLE -> stopForegroundAndSelf()
                    RecorderState.RECORDING -> {
                        updateNotification(
                            "Recording • ${formatElapsed(status.elapsedMs)}",
                            isPaused = false
                        )
                    }
                    RecorderState.PAUSED -> {
                        updateNotification(
                            "Paused • ${formatElapsed(status.elapsedMs)}",
                            isPaused = true
                        )
                    }
                }
            }
        }
    }

    private fun promoteToForeground(text: String, isPaused: Boolean) {
        val notification = buildNotification(text, isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String, isPaused: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text, isPaused))
    }

    private fun buildNotification(contentText: String, isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingService::class.java).apply {
                action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RecordingService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle("Dhvani Recorder")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (isPaused) "Resume" else "Pause",
                toggleActionIntent
            )
            .addAction(
                0,
                "Stop",
                stopIntent
            )
            .build()
    }

    private fun stopForegroundAndSelf() {
        statusJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio Recording",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows active MP3 recording controls"
            }
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun formatElapsed(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    companion object {
        private const val CHANNEL_ID = "dhvani_recording_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "in.satishyadav.dhvani.action.START"
        const val ACTION_PAUSE = "in.satishyadav.dhvani.action.PAUSE"
        const val ACTION_RESUME = "in.satishyadav.dhvani.action.RESUME"
        const val ACTION_STOP = "in.satishyadav.dhvani.action.STOP"
        const val ACTION_DISCARD = "in.satishyadav.dhvani.action.DISCARD"

        private const val EXTRA_SAMPLE_RATE = "extra_sample_rate"
        private const val EXTRA_BITRATE = "extra_bitrate"
        private const val EXTRA_CHANNELS = "extra_channels"
        private const val EXTRA_QUALITY = "extra_quality"

        fun start(context: Context, settings: RecorderSettings) {
            val intent = Intent(context, RecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SAMPLE_RATE, settings.sampleRate)
                putExtra(EXTRA_BITRATE, settings.bitrateKbps)
                putExtra(EXTRA_CHANNELS, settings.channels)
                putExtra(EXTRA_QUALITY, settings.lameQuality)
            }
            context.startForegroundService(intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, RecordingService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }
}
