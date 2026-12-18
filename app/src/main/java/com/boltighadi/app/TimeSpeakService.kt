package com.boltighadi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.VolumeProviderCompat

class TimeSpeakService : Service() {

    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var announcer: TimeAnnouncer
    private lateinit var audioManager: AudioManager

    private var audioTrack: AudioTrack? = null
    @Volatile private var silenceRunning = false
    private var silenceThread: Thread? = null

    private var lastUpPressTime = 0L

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        ensureChannel(this)
        startInForeground()
        announcer = TimeAnnouncer(this)
        setupMediaSession()
        startSilentAudio()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startInForeground() {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("बोलती घड़ी चालू है")
            .setContentText("समय सुनने के लिए वॉल्यूम अप दो बार दबाएँ")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    @Suppress("DEPRECATION")
    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "BoltiGhadiSession")
        mediaSession.setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
        )

        val volumeProvider = object : VolumeProviderCompat(VOLUME_CONTROL_RELATIVE, 100, 50) {
            override fun onAdjustVolume(direction: Int) {
                handleVolumeKey(direction)
            }
        }
        mediaSession.setPlaybackToRemote(volumeProvider)

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE)
                .setState(PlaybackStateCompat.STATE_PLAYING, 0L, 1f, SystemClock.elapsedRealtime())
                .build()
        )
        mediaSession.isActive = true
    }

    private fun handleVolumeKey(direction: Int) {
        when {
            direction > 0 -> {
                val now = SystemClock.elapsedRealtime()
                if (lastUpPressTime != 0L && now - lastUpPressTime <= DOUBLE_PRESS_MS) {
                    lastUpPressTime = 0L
                    announcer.announce()
                } else {
                    lastUpPressTime = now
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI
                    )
                }
            }
            direction < 0 -> {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI
                )
            }
        }
    }

    private fun startSilentAudio() {
        try {
            val sampleRate = 44100
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf.coerceAtLeast(4096))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            audioTrack = track
            track.play()
            silenceRunning = true
            silenceThread = Thread {
                val silence = ByteArray(4096)
                while (silenceRunning) {
                    val written = track.write(silence, 0, silence.size)
                    if (written < 0) break
                }
            }.also {
                it.isDaemon = true
                it.start()
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        isRunning = false
        silenceRunning = false
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
        mediaSession.isActive = false
        mediaSession.release()
        announcer.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "bolti_ghadi_channel"
        const val NOTIF_ID = 1001
        const val ACTION_STOP = "com.boltighadi.app.STOP"
        const val PREFS = "bolti_ghadi_prefs"
        const val KEY_ENABLED = "service_enabled"
        private const val DOUBLE_PRESS_MS = 500L

        @Volatile
        var isRunning = false

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID, "बोलती घड़ी", NotificationManager.IMPORTANCE_LOW
                    ).apply { setShowBadge(false) }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun start(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, true).apply()
            ContextCompat.startForegroundService(context, Intent(context, TimeSpeakService::class.java))
        }

        fun stop(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, false).apply()
            context.stopService(Intent(context, TimeSpeakService::class.java))
        }
    }
}
