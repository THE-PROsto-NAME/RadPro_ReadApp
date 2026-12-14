package ru.radpro.dosimeter

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

class AlarmNotifier(private val ctx: Context) {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31)
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else
            @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    private var tone: ToneGenerator? = null

    fun fire(vibrate: Boolean, sound: Boolean) {
        if (vibrate) {
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
        }
        if (sound) {
            try {
                val t = tone ?: ToneGenerator(AudioManager.STREAM_ALARM, 100).also { tone = it }
                t.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800)
            } catch (_: RuntimeException) { }
        }
    }

    fun release() {
        tone?.release()
        tone = null
        vibrator?.cancel()
    }
}
