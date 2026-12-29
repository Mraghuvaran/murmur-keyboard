package app.murmur.voice.asr

import android.content.Context
import app.murmur.voice.data.ModelPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

class ModelRepository(private val context: Context) {
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private val http = OkHttpClient.Builder().build()
    private val mutex = Mutex()
    private val _packs = MutableStateFlow<List<ModelPack>>(emptyList())
    val packs: StateFlow<List<ModelPack>> = _packs.asStateFlow()
    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()
    private val _downloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloads: StateFlow<Map<String, Float>> = _downloads.asStateFlow()
    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors.asStateFlow()
    private var loadedId: String? = null
    private var loadedHandle: Long = 0
    private var initialized = false

    suspend fun initialize() = mutex.withLock {
        if (initialized) return@withLock
        withContext(Dispatchers.IO) {
            _packs.value = Json.decodeFromString(context.assets.open("models.json").bufferedReader().readText())
            unpackAsset("en-ru-uk.tzf.gz", "en-ru-uk.tzf")
            unpackAsset("silero_vad.onnx.gz", "silero_vad.onnx")
            unpackAsset("tinypar.tpar.gz", "tinypar.tpar")
            refreshInstalled()
            initialized = true
        }
    }

    fun isInstalled(id: String) = id in _installed.value

    fun modelFile(id: String) = File(dir, "$id.tzf")

    suspend fun refreshInstalled() = withContext(Dispatchers.IO) {
        _installed.value = _packs.value.filter { modelFile(it.id).isFile }.map { it.id }.toSet()
    }

    suspend fun load(id: String): Long = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (loadedId == id && loadedHandle != 0L) return@withContext loadedHandle
            releaseLocked()
            val asr = modelFile(id)
            require(asr.isFile) { "This language pack is not installed." }
            val handle = TinyAsrBridge.nativeLoad(
                asr.absolutePath,
                File(dir, "silero_vad.onnx").absolutePath,
                File(dir, "tinypar.tpar").absolutePath,
                Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
            )
            check(handle != 0L) { "The speech engine could not start." }
            loadedId = id
            loadedHandle = handle
            handle
        }
    }

    suspend fun release() = mutex.withLock { withContext(Dispatchers.IO) { releaseLocked() } }

    private fun releaseLocked() {
        if (loadedHandle != 0L) TinyAsrBridge.nativeFreeModels(loadedHandle)
        loadedHandle = 0
        loadedId = null
    }

    suspend fun download(pack: ModelPack) = withContext(Dispatchers.IO) {
        setDownload(pack.id, 0f)
        clearError(pack.id)
        val gz = File(dir, "${pack.id}.tzf.gz.part")
        val out = File(dir, "${pack.id}.tzf.part")
        try {
            val request = Request.Builder()
                .url("https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/${pack.fileName}")
                .header("User-Agent", "Murmur-Android/1.0")
                .build()
            http.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Download failed (HTTP ${response.code})." }
                val body = response.body ?: error("Empty model response.")
                body.byteStream().use { input ->
                    gz.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            total += read
                            setDownload(pack.id, total.toFloat() / pack.bytes)
                        }
                    }
                }
            }
            check(sha256(gz) == pack.sha256) { "Model integrity check failed. Please try again." }
            GZIPInputStream(gz.inputStream()).use { input -> copyStream(input, out) }
            check(out.renameTo(modelFile(pack.id))) { "Could not finish installing the model." }
            gz.delete()
            refreshInstalled()
        } catch (e: Exception) {
            gz.delete()
            out.delete()
            setError(pack.id, e.message ?: "Download failed.")
        } finally {
            setDownload(pack.id, 0f)
        }
    }

    suspend fun delete(pack: ModelPack) = withContext(Dispatchers.IO) {
        if (loadedId == pack.id) release()
        modelFile(pack.id).delete()
        refreshInstalled()
    }

    private suspend fun unpackAsset(asset: String, target: String) {
        val file = File(dir, target)
        if (!file.isFile) {
            try {
                context.assets.open("models/$asset").use { input ->
                    GZIPInputStream(input).use { gzip -> copyStream(gzip, file) }
                }
            } catch (_: FileNotFoundException) {
                context.assets.open("models/$target").use { input -> copyStream(input, file) }
            }
        }
    }

    private fun copyStream(input: InputStream, output: File) {
        output.outputStream().use { out -> input.copyTo(out) }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun setDownload(id: String, progress: Float) {
        _downloads.value = if (progress > 0f) _downloads.value + (id to progress.coerceIn(0f, 1f))
        else _downloads.value - id
    }

    private fun setError(id: String, message: String) { _errors.value = _errors.value + (id to message) }
    fun clearError(id: String) { _errors.value = _errors.value - id }
}
