package app.murmur.voice.asr

/**
 * The native recognizer calls one dictation needs. [TinyAsrEngine] is the production implementation;
 * unit tests substitute a fake that records call order.
 *
 * Threading contract (enforced by [app.murmur.voice.keyboard.DictationController]): [newSession] is called
 * before any audio exists, then the handle is handed to a single inference thread that is the only caller of
 * [push], [finish] and [freeSession], strictly in that order. Implementations therefore never have to be
 * thread-safe for one session: no two of these calls can overlap.
 */
interface AsrEngine {
    fun newSession(models: Long, language: String, beam: Int): Long
    fun push(session: Long, pcm: FloatArray): String
    fun finish(session: Long): String
    fun freeSession(session: Long)
}

/**
 * Microphone capture. [Recorder] is the production implementation.
 *
 * [start] returns once the reader thread is running; [onLevel], [onAudio] and [onError] fire on the capture
 * thread. [stop] and [abort] are idempotent, may be called from any thread, and do not return while the
 * reader is still able to invoke [onAudio] (a stuck reader is released and reported through the log hook).
 */
interface AudioRecorder {
    fun start(onLevel: (Float) -> Unit, onAudio: (FloatArray) -> Unit, onError: (Throwable) -> Unit)
    /** Stops capture, waits for the reader thread and releases the microphone. Idempotent. */
    fun stop()
    /** Like [stop] but signals that whatever was not delivered yet is no longer wanted. Idempotent. */
    fun abort()
}

/**
 * A native model handle pinned for one dictation, together with the language code the loaded model actually
 * recognizes (the requested language may have been substituted by the installed pack's first language).
 */
class ModelLease(val handle: Long, val language: String)

/**
 * Pins the loaded model for the lifetime of one dictation so it cannot be freed while a native session
 * might still reference it. [acquire] may throw when no model can recognize the language.
 */
interface ModelGate {
    suspend fun acquire(language: String): ModelLease
    fun release(handle: Long)
}

/** Production [AsrEngine] over the JNI bridge. All serialisation is provided by the controller's worker. */
object TinyAsrEngine : AsrEngine {
    override fun newSession(models: Long, language: String, beam: Int): Long =
        TinyAsrBridge.nativeNewSession(models, language, beam)

    override fun push(session: Long, pcm: FloatArray): String = TinyAsrBridge.nativePush(session, pcm)

    override fun finish(session: Long): String = TinyAsrBridge.nativeFinish(session)

    override fun freeSession(session: Long) = TinyAsrBridge.nativeFreeSession(session)
}
