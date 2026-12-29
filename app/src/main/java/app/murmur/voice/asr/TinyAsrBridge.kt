package app.murmur.voice.asr

object TinyAsrBridge {
    init { System.loadLibrary("murmur") }

    external fun nativeVersion(): Int
    external fun nativeLoad(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long
    external fun nativeFreeModels(handle: Long)
    external fun nativeNewSession(models: Long, language: String, beam: Int): Long
    external fun nativePush(session: Long, samples: FloatArray): String
    external fun nativeFinish(session: Long): String
    external fun nativeFreeSession(session: Long)
    external fun nativeNewFile(models: Long, language: String, beam: Int): Long
    external fun nativeFilePush(file: Long, samples: FloatArray)
    external fun nativeFileNext(file: Long): String?
    external fun nativeFileFinish(file: Long)
    external fun nativeFreeFile(file: Long)
}
