package app.murmur.voice.asr

/**
 * Raw JNI entry points for TinyASR (app/src/main/cpp/murmur_jni.c).
 *
 * The shim holds no locks and the native library is not thread-safe per session object
 * (tinyasr.h: "Not thread-safe per object"), so these functions must never be called concurrently for one
 * session handle. [app.murmur.voice.keyboard.DictationController] guarantees that by running newSession ->
 * push* -> finish -> freeSession for a dictation in that order on one inference thread (see
 * [app.murmur.voice.keyboard.InferenceWorker]). Do not call them directly from UI or audio code.
 *
 * Handles are raw native pointers; a freed handle must never be used again. [ModelRepository] keeps model
 * handles alive while a session is pinned (ref-counted).
 *
 * The file-transcription entry points that the C shim still exports (tinyasr_file_*) are intentionally not
 * declared here: nothing in the app transcribes files, and an unreferenced extern only hides that.
 */
object TinyAsrBridge {
    init { System.loadLibrary("murmur") }

    external fun nativeVersion(): Int
    external fun nativeLoad(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long
    external fun nativeFreeModels(handle: Long)
    external fun nativeNewSession(models: Long, language: String, beam: Int): Long
    external fun nativePush(session: Long, samples: FloatArray): String
    external fun nativeFinish(session: Long): String
    external fun nativeFreeSession(session: Long)
}
