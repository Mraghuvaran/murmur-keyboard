package app.murmur.voice.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import app.murmur.voice.R

/**
 * Soft, synthesised key-click used by the typed keyboard. The click is a small original WAV in
 * `res/raw/key_click.wav`; playback rate is varied per key so letters, space and return sound
 * slightly different without shipping several assets.
 *
 * The click is routed to the media stream (`USAGE_GAME`), so the phone's volume buttons and media
 * volume control it directly, and Murmur's own volume slider scales it on top. If the sample has not
 * finished loading yet, the system key-click effect is used as a fallback for that first press.
 */
internal class KeySoundPlayer(context: Context) {
    private val appContext = context.applicationContext
    private val fallback = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val pool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val clickId: Int = pool.load(appContext, R.raw.key_click, 1)

    fun play(rate: Float = 1f, volume: Float = 1f) {
        val v = volume.coerceIn(0f, 1f)
        val streamId = pool.play(clickId, v, v, 1, 0, rate.coerceIn(0.5f, 2f))
        if (streamId == 0) {
            // Sample not decoded yet (or SoundPool refused): fall back to the system click.
            fallback?.playSoundEffect(AudioManager.FX_KEY_CLICK, v)
        }
    }

    fun release() {
        runCatching { pool.release() }
    }

}
