package app.murmur.voice.keyboard

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/** Pure mappings between Murmur's 0–100 sliders and the physical feedback parameters. */
internal object KeyFeedbackLevels {
    const val DEFAULT_VOLUME_PERCENT = 40
    const val DEFAULT_VIBRATION_PERCENT = 60

    /** Murmur volume slider (0–100) → relative gain passed to SoundPool (0–1). */
    fun soundGain(percent: Int): Float = percent.coerceIn(0, 100) / 100f

    /** Murmur vibration slider (0–100) → VibrationEffect amplitude (1–255). */
    fun vibrationAmplitude(percent: Int): Int =
        (20 + percent.coerceIn(0, 100) * 235 / 100).coerceIn(1, 255)

    /** Murmur vibration slider (0–100) → tick length; longer when the device lacks amplitude control. */
    fun vibrationDurationMs(percent: Int, longPress: Boolean = false): Long {
        val level = percent.coerceIn(0, 100)
        val base = if (longPress) 26L else 16L
        return base + level / 10L
    }
}

/**
 * Typing haptics whose strength is controlled by Murmur while still honouring the phone's
 * Touch vibration (`haptic_feedback_enabled`) setting. Uses `VibrationEffect` amplitude when the
 * device supports it, falling back to the default amplitude on devices without amplitude control.
 */
internal class KeyHaptics(context: Context) {
    private val appContext = context.applicationContext
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    private val hasAmplitudeControl: Boolean = vibrator?.hasAmplitudeControl() == true

    fun tick(percent: Int, longPress: Boolean = false) {
        val device = vibrator ?: return
        if (percent <= 0 || !device.hasVibrator() || !systemHapticsEnabled()) return
        val duration = KeyFeedbackLevels.vibrationDurationMs(percent, longPress)
        val amplitude = if (hasAmplitudeControl) {
            KeyFeedbackLevels.vibrationAmplitude(percent)
        } else {
            VibrationEffect.DEFAULT_AMPLITUDE
        }
        val effect = VibrationEffect.createOneShot(duration, amplitude)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                device.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            } else {
                device.vibrate(effect)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun systemHapticsEnabled(): Boolean =
        Settings.System.getInt(appContext.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    fun release() {
        runCatching { vibrator?.cancel() }
    }
}
