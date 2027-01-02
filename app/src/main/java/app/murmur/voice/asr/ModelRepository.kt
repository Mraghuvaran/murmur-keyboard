package app.murmur.voice.asr

import android.content.Context
import app.murmur.voice.Diagnostics
import app.murmur.voice.data.ModelPack
import app.murmur.voice.data.ResolvedModel
import app.murmur.voice.data.resolveModel
import kotlinx.coroutines.CancellationException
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

/**
 * Ref-counted bookkeeping for native model handles.
 *
 * The native models are referenced by every live session (`CSession` holds `&'static Models`), so freeing a
 * handle while a dictation is running is a use-after-free. A handle is therefore freed exactly when it has
 * been retired (superseded by another model, deleted, or explicitly released) *and* no dictation holds a pin
 * on it. Pinned-but-retired handles stay in RAM until their last [release]; the native free always runs
 * outside the lock.
 *
 * Pure Kotlin on purpose: unit tested on the JVM (`ModelHandlesTest`) without Android or JNI.
 */
internal class ModelHandles(private val free: (Long) -> Unit) {
    private class Entry(val id: String, val handle: Long) {
        var pins = 0
        var retired = false
    }

    private val lock = Any()
    private var current: Entry? = null
    private val retired = ArrayList<Entry>()

    /** The handle currently loaded for [id], or 0 when [id] is not the loaded model. */
    fun loadedHandle(id: String): Long = synchronized(lock) { current?.takeIf { it.id == id }?.handle ?: 0L }

    /** Makes [handle] the loaded model for [id] (unpinned) and retires the previous model. */
    fun install(id: String, handle: Long): Long {
        val fresh = Entry(id, handle)
        val toFree = ArrayList<Long>(1)
        synchronized(lock) {
            current?.let { retireLocked(it, toFree) }
            current = fresh
        }
        toFree.forEach(free)
        return handle
    }

    /** Pins the loaded model for [id] once; returns 0 when [id] is not the loaded model. */
    fun pin(id: String): Long = synchronized(lock) {
        val entry = current
        if (entry != null && entry.id == id) {
            entry.pins++
            entry.handle
        } else 0L
    }

    /** Drops one pin taken by [pin]. A retired handle is freed when its last pin goes away. */
    fun release(handle: Long) {
        var toFree = 0L
        synchronized(lock) {
            val entry = current?.takeIf { it.handle == handle } ?: retired.firstOrNull { it.handle == handle }
            if (entry == null) return
            if (entry.pins > 0) entry.pins--
            if (entry.pins == 0 && entry.retired) {
                retired.remove(entry)
                toFree = entry.handle
            }
        }
        if (toFree != 0L) free(toFree)
    }

    /** Retires the loaded model (only when its id matches [id]; any model when [id] is null). */
    fun retire(id: String? = null) {
        val toFree = ArrayList<Long>(1)
        synchronized(lock) {
            val entry = current ?: return
            if (id != null && entry.id != id) return
            retireLocked(entry, toFree)
            current = null
        }
        toFree.forEach(free)
    }

    /** Handles currently alive: the loaded one plus retired ones still pinned. Diagnostics and tests. */
    fun liveHandles(): Int = synchronized(lock) { (if (current != null) 1 else 0) + retired.size }

    /** Pins currently held across all live handles. Diagnostics and tests. */
    fun pins(): Int = synchronized(lock) { (current?.pins ?: 0) + retired.sumOf { it.pins } }

    private fun retireLocked(entry: Entry, toFree: MutableList<Long>) {
        entry.retired = true
        if (entry.pins == 0) {
            toFree += entry.handle
        } else if (entry !in retired) {
            retired += entry
        }
    }
}

class ModelRepository(private val context: Context) {
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private val http = OkHttpClient.Builder().build()
    private val mutex = Mutex()
    private val handles = ModelHandles { handle ->
        Diagnostics.event("models.free handle=$handle")
        TinyAsrBridge.nativeFreeModels(handle)
    }
    private val _packs = MutableStateFlow<List<ModelPack>>(emptyList())
    val packs: StateFlow<List<ModelPack>> = _packs.asStateFlow()
    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()
    private val _downloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloads: StateFlow<Map<String, Float>> = _downloads.asStateFlow()
    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors.asStateFlow()
    private var initialized = false

    suspend fun initialize() = mutex.withLock {
        if (initialized) return@withLock
        withContext(Dispatchers.IO) {
            _packs.value = Json.decodeFromString(context.assets.open("models.json").bufferedReader().readText())
            unpackAsset("en.tzf.gz", "en.tzf")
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

    /** Resolves [language] to an installed pack and its exact engine language code (see [resolveModel]). */
    fun resolve(language: String): ResolvedModel? = resolveModel(language, _packs.value, _installed.value)

    /**
     * Loads [id] on demand and keeps it as the cached model. Does not pin it: a later [load]/[delete]/
     * [release] retires it immediately, unless a dictation pinned it through [acquire].
     */
    suspend fun load(id: String): Long = mutex.withLock {
        withContext(Dispatchers.IO) { ensureLoadedLocked(id) }
    }

    /**
     * Pins the installed model [id] for one dictation. The returned handle stays valid until [releaseHandle];
     * while pinned, [load] of another model, [delete] or [release] retire the model but defer the native free.
     * Throws when the model is not installed or cannot be loaded.
     */
    suspend fun acquire(id: String): Long = mutex.withLock {
        val acquired = java.util.concurrent.atomic.AtomicLong(0L)
        try {
            withContext(Dispatchers.IO) {
                var handle = handles.pin(id)
                if (handle == 0L) {
                    ensureLoadedLocked(id)
                    handle = handles.pin(id)
                }
                check(handle != 0L) { "The speech engine could not start." }
                acquired.set(handle)
                Diagnostics.event("models.acquire id=$id handle=$handle")
                handle
            }
        } catch (ce: CancellationException) {
            // The caller was cancelled while this was returning: it will never see the handle, so drop the pin
            // again instead of stranding a reference that would keep the model alive forever.
            val handle = acquired.getAndSet(0L)
            if (handle != 0L) handles.release(handle)
            throw ce
        }
    }

    /** Drops the pin taken by [acquire]. The model stays loaded as a cache unless it was retired meanwhile. */
    fun releaseHandle(handle: Long) = handles.release(handle)

    suspend fun release() = mutex.withLock { withContext(Dispatchers.IO) { handles.retire() } }

    /** Must be called while holding [mutex]. */
    private fun ensureLoadedLocked(id: String): Long {
        handles.loadedHandle(id).takeIf { it != 0L }?.let { return it }
        val asr = modelFile(id)
        require(asr.isFile) { "This language pack is not installed." }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val handle = TinyAsrBridge.nativeLoad(
            asr.absolutePath,
            File(dir, "silero_vad.onnx").absolutePath,
            File(dir, "tinypar.tpar").absolutePath,
            threads,
        )
        check(handle != 0L) { "The speech engine could not start." }
        handles.install(id, handle)
        Diagnostics.event("models.load id=$id threads=$threads handle=$handle")
        return handle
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

    /**
     * Removes the installed model. If a dictation still has the model pinned, the native model stays in RAM
     * until that dictation ends (the file is already loaded, so deleting it is safe).
     */
    suspend fun delete(pack: ModelPack) = withContext(Dispatchers.IO) {
        handles.retire(pack.id)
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
