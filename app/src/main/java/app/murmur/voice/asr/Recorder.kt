package app.murmur.voice.asr

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import app.murmur.voice.Diagnostics
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TAG = "Recorder"

/** Pulls 16 kHz mono PCM16 frames. Production: [AudioRecordSource]; unit tests: a scripted fake. */
interface PcmSource {
    /**
     * Reads up to [count] samples into [buffer]. Returns the number of samples read, or a negative
     * `AudioRecord` error code (see [AudioReadException]).
     */
    fun read(buffer: ShortArray, count: Int): Int

    /** Unblocks a pending [read] so the capture thread can exit. Idempotent and safe from any thread. */
    fun stop()

    /** Stops and releases the microphone. Idempotent and safe from any thread. */
    fun close()
}

/** A negative `AudioRecord.read` result, surfaced instead of being treated as "no audio yet". */
class AudioReadException(val code: Int) : IllegalStateException(
    when (code) {
        -2 -> "Microphone read failed: bad value ($code)"
        -3 -> "Microphone read failed: invalid operation ($code)"
        -6 -> "Microphone read failed: audio device disconnected ($code)"
        else -> "Microphone read failed (error $code)"
    },
)

/**
 * The capture loop. Reads [chunkSamples] frames, converts them to mono float in [-1, 1] and hands them to
 * [onAudio]. Every exit path (stop request, read error, exception in a callback) closes the source exactly
 * once, so a failed or cancelled dictation can never leave the microphone hot.
 *
 * Deliberately free of Android types so it can be unit tested on the JVM.
 */
internal class AudioPump(
    private val source: PcmSource,
    private val chunkSamples: Int,
    private val isRunning: () -> Boolean,
    private val onLevel: (Float) -> Unit,
    private val onAudio: (FloatArray) -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    fun run() {
        val shorts = ShortArray(chunkSamples)
        val floats = FloatArray(chunkSamples)
        try {
            while (isRunning()) {
                val count = source.read(shorts, shorts.size)
                if (count < 0) {
                    // An error code is a dead microphone, not "no audio yet": report it and stop instead of spinning.
                    if (isRunning()) runCatching { onError(AudioReadException(count)) }
                    return
                }
                if (count == 0) continue
                val used = count.coerceAtMost(shorts.size)
                var sum = 0.0
                for (i in 0 until used) {
                    val sample = shorts[i] / 32768f
                    floats[i] = sample
                    sum += sample * sample
                }
                onLevel(sqrt(sum / used).toFloat().coerceIn(0f, 1f))
                onAudio(floats.copyOf(used))
            }
        } catch (t: Throwable) {
            // A callback (or the read itself) failed while we were still meant to be recording.
            if (isRunning()) runCatching { onError(t) }
        } finally {
            runCatching { source.close() }
        }
    }
}

/**
 * Microphone capture for dictation.
 *
 * The reader thread only reads audio, converts it to float and invokes [AudioRecorder.start]'s `onAudio`
 * callback; the heavy recognizer work belongs on another thread (the controller enqueues into its inference
 * worker). That keeps the AudioRecord ring buffer draining and means [stop]/[abort] can wait for the reader
 * to exit without blocking on a decode.
 *
 * [sourceFactory], [chunkSamples] and [log] are injectable for JVM unit tests; production uses the defaults.
 */
@SuppressLint("MissingPermission")
class Recorder(
    private val sourceFactory: () -> PcmSource = { AudioRecordSource() },
    private val chunkSamples: Int = CHUNK_SAMPLES,
    private val log: (String, Throwable?) -> Unit = { message, error -> Diagnostics.log(TAG, message, error) },
) : AudioRecorder {
    private class Capture(
        val source: PcmSource,
        val running: AtomicBoolean,
        val done: CountDownLatch,
        val thread: Thread,
    )

    private val lock = Any()
    private var capture: Capture? = null

    override fun start(onLevel: (Float) -> Unit, onAudio: (FloatArray) -> Unit, onError: (Throwable) -> Unit) {
        // Defensive: a previous capture that was never stopped must not keep the microphone open.
        val previous = synchronized(lock) { capture.also { capture = null } }
        if (previous != null) {
            log("a previous capture was still active; releasing it before starting a new one", null)
            finishCapture(previous)
        }
        // Throws when the microphone cannot be opened; the caller reports the failure and nothing is left open.
        val source = sourceFactory()
        val running = AtomicBoolean(true)
        val done = CountDownLatch(1)
        val pump = AudioPump(source, chunkSamples, { running.get() }, onLevel, onAudio, onError)
        val thread = Thread(
            {
                try {
                    pump.run()
                } finally {
                    done.countDown()
                }
            },
            "murmur-recorder",
        )
        val active = Capture(source, running, done, thread)
        synchronized(lock) { capture = active }
        try {
            thread.start()
        } catch (t: Throwable) {
            // The reader never ran: forget the capture and release the microphone here.
            synchronized(lock) { if (capture === active) capture = null }
            active.running.set(false)
            runCatching { source.close() }
            throw t
        }
    }

    override fun stop() = shutdown()

    override fun abort() = shutdown()

    private fun shutdown() {
        val active = synchronized(lock) { capture.also { capture = null } } ?: return
        finishCapture(active)
    }

    private fun finishCapture(active: Capture) {
        active.running.set(false)
        // Unblocks a pending read (AudioRecord.stop() is safe to call from another thread).
        runCatching { active.source.stop() }
        active.thread.join(JOIN_TIMEOUT_MS)
        if (active.thread.isAlive) {
            // The reader is wedged in a read() that stop() did not unblock: release the microphone from here so
            // the read returns, then give the reader one more chance to exit.
            log("capture thread did not exit within $JOIN_TIMEOUT_MS ms; releasing the microphone from the caller", null)
            runCatching { active.source.close() }
            active.thread.join(RELEASE_TIMEOUT_MS)
        }
        if (active.thread.isAlive) {
            // Nothing else can be done from here; the reader is released and can no longer reach the recognizer
            // (onAudio only enqueues into a bounded, non-blocking queue), so report the stuck thread loudly.
            log("capture thread is still alive after releasing the microphone", null)
        } else if (!active.done.await(1, TimeUnit.SECONDS)) {
            // The thread ended without running the pump (e.g. Thread.start() failed): make sure the mic is released.
            runCatching { active.source.close() }
            log("capture thread exited without signalling completion", null)
        }
    }

    /** The production source: a 16 kHz mono PCM16 [AudioRecord] with a one-second ring buffer. */
    @SuppressLint("MissingPermission")
    private class AudioRecordSource : PcmSource {
        private val record: AudioRecord
        private val closed = AtomicBoolean(false)

        init {
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minBuffer > 0) { "This device does not support 16 kHz recording." }
            // One second of audio (the old buffer was ~128 ms). The capture thread no longer decodes, so this
            // only has to absorb scheduling jitter instead of decode stalls.
            val bufferBytes = maxOf(minBuffer, SAMPLE_RATE * BYTES_PER_SAMPLE * BUFFER_SECONDS)
            val audio = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, bufferBytes,
            )
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { audio.release() }
                error("The microphone could not be opened.")
            }
            try {
                audio.startRecording()
            } catch (t: Throwable) {
                runCatching { audio.release() }
                throw t
            }
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { audio.release() }
                error("The microphone could not be started.")
            }
            record = audio
        }

        override fun read(buffer: ShortArray, count: Int): Int = record.read(buffer, 0, count)

        override fun stop() {
            if (!closed.get()) runCatching { record.stop() }
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                runCatching { record.stop() }
                runCatching { record.release() }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val BYTES_PER_SAMPLE = 2
        const val BUFFER_SECONDS = 1
        const val CHUNK_SAMPLES = 1_600 // 100 ms
        private const val JOIN_TIMEOUT_MS = 2_000L
        private const val RELEASE_TIMEOUT_MS = 1_000L
    }
}
