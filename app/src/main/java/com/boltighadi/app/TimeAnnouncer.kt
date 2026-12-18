package com.boltighadi.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Calendar
import java.util.Locale

class TimeAnnouncer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingAnnounce = false
    private var savedVolume = -1

    @Volatile
    var hindiAvailable = true
        private set

    private val restoreRunnable = Runnable { restoreVolume() }

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("hi", "IN"))
                hindiAvailable = result != TextToSpeech.LANG_MISSING_DATA &&
                        result != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setSpeechRate(0.85f)
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { restoreVolume() }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { restoreVolume() }
                    }
                })
                ready = true
                if (pendingAnnounce) {
                    pendingAnnounce = false
                    announce()
                }
            }
        }
    }

    fun announce() {
        if (!ready) {
            pendingAnnounce = true
            return
        }
        mainHandler.post {
            boostVolumeIfLow()
            tts?.speak(buildHindiTimeText(), TextToSpeech.QUEUE_FLUSH, null, "bolti_ghadi")
            mainHandler.removeCallbacks(restoreRunnable)
            mainHandler.postDelayed(restoreRunnable, 20_000)
        }
    }

    private fun boostVolumeIfLow() {
        try {
            if (savedVolume >= 0) return
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val target = max / 2
            if (current < target) {
                savedVolume = current
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
        } catch (_: SecurityException) {
        }
    }

    private fun restoreVolume() {
        mainHandler.removeCallbacks(restoreRunnable)
        if (savedVolume >= 0) {
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, savedVolume, 0)
            } catch (_: SecurityException) {
            }
            savedVolume = -1
        }
    }

    fun shutdown() {
        restoreVolume()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    companion object {
        fun buildHindiTimeText(cal: Calendar = Calendar.getInstance()): String {
            val hour24 = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            val period = when (hour24) {
                in 5..11 -> "सुबह"
                in 12..15 -> "दोपहर"
                in 16..18 -> "शाम"
                else -> "रात"
            }
            var hour12 = hour24 % 12
            if (hour12 == 0) hour12 = 12
            return if (minute == 0) {
                "अभी $period के $hour12 बजे हैं"
            } else {
                "अभी $period के $hour12 बजकर $minute मिनट हुए हैं"
            }
        }
    }
}
