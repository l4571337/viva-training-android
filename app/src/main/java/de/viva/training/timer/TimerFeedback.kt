package de.viva.training.timer

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

fun interface TimerSignalEmitter {
    fun signal()
}

class TimerFeedback(context: Context) : TimerSignalEmitter {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())

    override fun signal() {
        playTone()
        vibrate()
    }

    fun playTone() {
        try {
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
            generator.startTone(ToneGenerator.TONE_PROP_ACK, 700)
            handler.postDelayed({ generator.release() }, 900)
        } catch (_: RuntimeException) {
            // Kein Ton möglich, wenn das Gerät stummgeschaltet ist oder keine Audio-Ressource frei ist.
        }
    }

    fun vibrate() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return
            val effect = VibrationEffect.createOneShot(650L, VibrationEffect.DEFAULT_AMPLITUDE)
            vibrator.vibrate(effect)
        } catch (_: RuntimeException) {
            // Vibration ist eine zusätzliche, nicht kritische Rückmeldung.
        }
    }
}
