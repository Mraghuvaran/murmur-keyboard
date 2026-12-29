package app.murmur.voice.asr

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

@SuppressLint("MissingPermission")
class Recorder {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private val running = AtomicBoolean(false)
    @Volatile private var writer: WavWriter? = null

    fun start(file: File, onLevel: (Float) -> Unit, onAudio: (FloatArray) -> Unit, onError: (String) -> Unit) {
        val minBuffer = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuffer > 0) { "This device does not support 16 kHz recording." }
        val audio = AudioRecord(
            MediaRecorder.AudioSource.MIC, 16_000, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, 4096),
        )
        check(audio.state == AudioRecord.STATE_INITIALIZED) { "The microphone could not be opened." }
        val wav = WavWriter(file)
        record = audio
        writer = wav
        running.set(true)
        audio.startRecording()
        thread = Thread({
            val shorts = ShortArray(1600)
            val floats = FloatArray(1600)
            try {
                while (running.get()) {
                    val count = audio.read(shorts, 0, shorts.size)
                    if (count <= 0) continue
                    writer?.write(shorts, count)
                    var sum = 0.0
                    for (i in 0 until count) {
                        floats[i] = shorts[i] / 32768f
                        sum += floats[i] * floats[i]
                    }
                    onLevel(sqrt(sum / count).toFloat().coerceIn(0f, 1f))
                    onAudio(if (count == floats.size) floats.copyOf() else floats.copyOf(count))
                }
            } catch (e: Exception) {
                if (running.get()) onError(e.message ?: "Recording stopped unexpectedly.")
            }
        }, "murmur-recorder").also { it.start() }
    }

    fun stop(): Long {
        running.set(false)
        record?.let { audio ->
            try { audio.stop() } catch (_: IllegalStateException) { }
            thread?.join(2_000)
            audio.release()
        }
        record = null
        thread = null
        return try { writer?.finish(); 0L } finally { writer = null }
    }

    fun abort() {
        running.set(false)
        try { record?.stop() } catch (_: IllegalStateException) { }
        thread?.join(2_000)
        record?.release()
        record = null
        thread = null
        writer?.abort()
        writer = null
    }
}
