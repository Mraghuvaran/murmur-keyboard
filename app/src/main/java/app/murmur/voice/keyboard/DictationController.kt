package app.murmur.voice.keyboard

import app.murmur.voice.Diagnostics
import app.murmur.voice.asr.AsrEngine
import app.murmur.voice.asr.AudioRecorder
import app.murmur.voice.asr.ModelGate
import app.murmur.voice.asr.ModelLease
import app.murmur.voice.asr.TranscriptEvents
import app.murmur.voice.asr.TranscriptState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "Dictation"

/** User-visible phase of one dictation. Mutated only by [DictationController], always on its dispatcher. */
enum class DictationState { IDLE, STARTING, RECORDING, FINISHING }

/**
 * Everything the controller needs from the keyboard. Every call happens on the controller's coroutine
 * dispatcher (the IME main thread in production), never on the capture or inference thread.
 */
interface DictationUi {
    fun setDictation(preview: String, active: Boolean, processing: Boolean)
    fun amplitude(level: Float)
    /** Show [message] to the user (inline preview + toast). The controller has already returned to IDLE. */
    fun showError(message: String)
}

/**
 * Owns one dictation from mic-down to committed text: model/session preparation, microphone capture,
 * serialised inference and the single teardown path used by finish, cancel and failure.
 *
 * Threading model — the reason `nativePush` can never race `nativeFinish`/`nativeFreeSession`:
 *
 *  - The capture thread ([AudioRecorder]) only reads audio and calls [InferenceWorker.submit], a bounded
 *    non-blocking enqueue. It never touches the native session or any engine state, so a slow decode can no
 *    longer stall capture or drop microphone samples.
 *  - Every native call for the dictation is made either before the worker thread starts (`newSession`) or on
 *    the worker's single thread: `push` in queue order, then `finish`, then `freeSession` (in a `finally`).
 *    The session handle is held only by the worker; it is never read from a shared field by the audio thread.
 *  - Finishing first stops capture and waits for the reader thread to be dead ([AudioRecorder.stop]), then
 *    asks the worker to drain what was captured, call `finish`, free the session and exit; only then is the
 *    transcript read and committed. A cancelled/failed dictation is torn down the same way: the caller only
 *    aborts the recorder and asks the worker to end the session, and the worker frees it after any in-flight
 *    push has returned.
 *  - Cancelling while finishing never frees anything from the caller's thread: the bumped generation makes the
 *    finish coroutine skip the commit and the worker still owns the free.
 *
 * Injectable seams ([AsrEngine], [AudioRecorder], [ModelGate], [DictationUi], scope, dispatcher, log hooks)
 * keep this class free of Android types so the whole state machine is unit tested on the JVM.
 */
class DictationController(
    private val engine: AsrEngine,
    private val recorder: AudioRecorder,
    private val models: ModelGate,
    private val ui: DictationUi,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val language: () -> String,
    private val onCommit: (String) -> Unit,
    private val onHaptic: () -> Unit,
    private val beam: Int = DEFAULT_BEAM,
    queueCapacity: Int = DEFAULT_QUEUE_CAPACITY,
    private val log: (String, Throwable?) -> Unit = { message, error -> Diagnostics.log(TAG, message, error) },
    private val event: (String) -> Unit = { Diagnostics.event(it) },
) {
    @Volatile
    var state: DictationState = DictationState.IDLE
        private set

    private val transcriptLock = Any()

    /** Immutable snapshot. Written by the inference worker or the scope's thread, always under [transcriptLock]. */
    @Volatile
    private var transcript = TranscriptState()

    /** Bumped when in-flight work must be ignored: new dictation, release before ready, cancel, failure. */
    @Volatile
    private var generation = 0

    private var releaseRequested = false
    private var prepareJob: Job? = null
    private var finishJob: Job? = null
    private var idleResetJob: Job? = null
    private var activeWorker: InferenceWorker? = null
    private val queueCapacity = queueCapacity.coerceAtLeast(2)

    /** Mic pressed. Ignored unless idle. Returns immediately; nothing is captured until preparation finishes. */
    fun onMicDown() {
        if (state != DictationState.IDLE) return
        idleResetJob?.cancel()
        idleResetJob = null
        releaseRequested = false
        val gen: Int
        synchronized(transcriptLock) {
            transcript = TranscriptState()
            gen = ++generation
        }
        state = DictationState.STARTING
        // Nothing is captured yet: show a busy state ("preparing"), never "listening", until capture runs.
        ui.setDictation("", false, true)
        onHaptic()
        event("start gen=$gen")
        prepareJob = scope.launch { prepare(gen) }
    }

    /** Mic released. Before the model is ready this just cancels the pending start; while recording it finishes. */
    fun onMicUp() {
        when (state) {
            DictationState.IDLE -> Unit
            DictationState.STARTING -> {
                // Released before anything was captured: go idle at once. The pending prepare notices the
                // bumped generation and releases whatever it acquired without creating a session.
                releaseRequested = true
                synchronized(transcriptLock) { generation++ }
                state = DictationState.IDLE
                ui.setDictation("", false, false)
                event("released before ready")
            }
            DictationState.RECORDING -> finish()
            DictationState.FINISHING -> event("mic-up ignored while finishing")
        }
    }

    /**
     * Abandons the current dictation (input finished, keyboard window hidden, service destroyed, or a failure).
     * Safe to call at any time and repeatedly: the microphone is released synchronously, the session is ended
     * by the worker and freed after any in-flight push, and nothing is committed.
     */
    fun cancel() {
        idleResetJob?.cancel()
        idleResetJob = null
        val previous = state
        releaseRequested = true
        synchronized(transcriptLock) { generation++ }
        stopCaptureAndWorker()
        if (previous == DictationState.FINISHING) event("cancel while finishing")
        state = DictationState.IDLE
        ui.setDictation("", false, false)
    }

    /** Re-applies the current state to a freshly created keyboard view (e.g. after view recreation). */
    fun restoreUi() {
        when (state) {
            DictationState.IDLE -> ui.setDictation("", false, false)
            DictationState.STARTING -> ui.setDictation("", false, true)
            DictationState.RECORDING -> ui.setDictation(transcriptText(), true, false)
            DictationState.FINISHING -> ui.setDictation(transcriptText(), true, true)
        }
    }

    private suspend fun prepare(gen: Int) {
        val openedLease = AtomicReference<ModelLease?>(null)
        val openedSession = AtomicLong(0L)
        var handedOff = false
        try {
            // Read the requested language here (controller dispatcher) rather than on the IO thread.
            val requestedLanguage = language()
            val lease = withContext(ioDispatcher) {
                models.acquire(requestedLanguage).also { openedLease.set(it) }
            }
            if (releaseRequested || gen != generation) {
                event("released before model ready gen=$gen")
                return
            }
            val session = withContext(ioDispatcher) {
                engine.newSession(lease.handle, lease.language, beam).also { created ->
                    check(created != 0L) { "Could not start recognition." }
                    openedSession.set(created)
                }
            }
            if (releaseRequested || gen != generation) {
                event("released before capture gen=$gen")
                return
            }
            val worker = InferenceWorker(
                engine = engine,
                session = session,
                modelsHandle = lease.handle,
                models = models,
                capacity = queueCapacity,
                log = log,
                onEvents = { events -> handleEvents(gen, events) },
                onFailure = { error -> scope.launch { if (gen == generation) fail(error) } },
            )
            activeWorker = worker
            worker.start()
            handedOff = true
            recorder.start(
                onLevel = { level ->
                    scope.launch { if (gen == generation && state == DictationState.RECORDING) ui.amplitude(level) }
                },
                onAudio = { pcm -> worker.submit(pcm) },
                onError = { error -> scope.launch { if (gen == generation) fail(error) } },
            )
            state = DictationState.RECORDING
            ui.setDictation(transcriptText(), true, false)
            event("recording gen=$gen")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (gen == generation) fail(t) else event("abandoned start gen=$gen ${t.javaClass.simpleName}")
        } finally {
            if (!handedOff) {
                // Preparation never reached the worker: release the session (if one was created) before
                // dropping the model pin, so a failed or cancelled start cannot leak either resource.
                val session = openedSession.getAndSet(0L)
                if (session != 0L) runCatching { engine.freeSession(session) }.onFailure { log("freeSession after failed start", it) }
                val lease = openedLease.getAndSet(null)
                if (lease != null) runCatching { models.release(lease.handle) }.onFailure { log("model release after failed start", it) }
            }
        }
    }

    private fun finish() {
        val gen = generation
        val worker = activeWorker
        releaseRequested = true
        state = DictationState.FINISHING
        ui.setDictation(transcriptText(), true, true)
        event("finish gen=$gen")
        finishJob = scope.launch {
            try {
                withContext(ioDispatcher) {
                    // 1. Capture first: once the reader thread is dead nothing can be enqueued any more.
                    runCatching { recorder.stop() }.onFailure { log("recorder.stop failed", it) }
                    // 2. Then drain what was captured, finish the session, free it and release the model pin.
                    if (worker != null) {
                        worker.requestFinish()
                        worker.await()
                    }
                }
            } catch (ce: CancellationException) {
                // The service scope was cancelled (onDestroy). The worker still owns and frees the session;
                // cancel() has already reset the state and the UI.
                throw ce
            } catch (t: Throwable) {
                if (gen == generation) fail(t) else event("finish abandoned gen=$gen")
                return@launch
            }
            if (activeWorker === worker) activeWorker = null
            if (gen != generation) return@launch // cancelled while finishing: cancel() already reset state/UI
            val text = transcriptText().trim()
            state = DictationState.IDLE
            if (text.isNotBlank()) {
                onCommit(text)
                event("committed chars=${text.length} gen=$gen")
                onHaptic()
                idleResetJob = scope.launch {
                    delay(IDLE_PREVIEW_MS)
                    if (gen == generation && state == DictationState.IDLE) ui.setDictation("", false, false)
                }
            } else {
                ui.setDictation("", false, false)
                onHaptic()
            }
        }
    }

    /** Called on the inference worker thread for every push payload and for the final finish payload. */
    private fun handleEvents(gen: Int, events: String) {
        val text: String
        synchronized(transcriptLock) {
            if (gen != generation) return
            val next = TranscriptEvents.apply(transcript, events)
            transcript = next
            text = next.text
        }
        // Only a live recording may update the preview: a late event must never flip "Finishing" back to
        // "Listening" (or blank a newer dictation's preview).
        scope.launch {
            if (gen == generation && state == DictationState.RECORDING) ui.setDictation(text, true, false)
        }
    }

    /** Called on the controller's dispatcher (never on the capture or inference thread). */
    private fun fail(error: Throwable) {
        val message = error.message?.takeIf { it.isNotBlank() } ?: "Dictation stopped unexpectedly."
        log("dictation failed in state $state: $message", error)
        event("fail state=$state")
        stopCaptureAndWorker()
        synchronized(transcriptLock) { generation++ }
        state = DictationState.IDLE
        ui.showError(message)
    }

    /**
     * Releases the microphone and tells the worker to end the session. Never waits for the worker: whatever
     * push is in flight runs to completion on the worker thread and the session is freed there afterwards.
     */
    private fun stopCaptureAndWorker() {
        runCatching { recorder.abort() }.onFailure { log("recorder.abort failed", it) }
        val worker = activeWorker
        activeWorker = null
        if (worker != null) worker.requestAbort()
    }

    private fun transcriptText(): String = synchronized(transcriptLock) { transcript.text }

    companion object {
        const val DEFAULT_BEAM = 4
        /** 64 x 100 ms = 6.4 s of audio buffered between capture and the recognizer (~400 KB). */
        const val DEFAULT_QUEUE_CAPACITY = 64
        const val IDLE_PREVIEW_MS = 900L
    }
}

/**
 * Runs every native call of one dictation on one private thread: [AsrEngine.push] (in queue order),
 * [AsrEngine.finish] and [AsrEngine.freeSession], strictly in that order. The session handle is never touched
 * from any other thread, so a push can never overlap finish or free. The model pin is released only after the
 * session has been freed.
 *
 * The capture thread talks to it only through [submit] (bounded, non-blocking). [requestFinish] drains what
 * was already queued; [requestAbort] drops it; both skip [AsrEngine.finish] on abort. [await] blocks until the
 * session is freed and the thread has exited.
 */
internal class InferenceWorker(
    private val engine: AsrEngine,
    private val session: Long,
    private val modelsHandle: Long,
    private val models: ModelGate,
    capacity: Int,
    private val log: (String, Throwable?) -> Unit,
    private val onEvents: (String) -> Unit,
    private val onFailure: (Throwable) -> Unit,
) {
    private val queue = ArrayBlockingQueue<Any>(capacity.coerceAtLeast(2))
    private val done = CountDownLatch(1)
    private val wake = Any()
    @Volatile
    private var finishRequested = false
    @Volatile
    private var abortRequested = false
    private var dropped = 0
    private val thread = Thread({ run() }, "murmur-inference")

    @Volatile
    var failure: Throwable? = null
        private set

    fun start() {
        thread.start()
    }

    /**
     * Called from the capture thread for every 100 ms chunk. Never blocks and never calls into native code:
     * if the recognizer has fallen behind, the oldest queued chunk is dropped so the backlog stays bounded.
     */
    fun submit(pcm: FloatArray) {
        if (queue.offer(pcm)) return
        queue.poll()
        if (!queue.offer(pcm)) return
        val total = ++dropped
        if (total == 1 || total % 50 == 0) log("inference backlog: dropped $total audio chunk(s)", null)
    }

    /** Drain everything already queued, finish the session, free it and exit. */
    fun requestFinish() {
        finishRequested = true
        queue.offer(wake)
    }

    /** Drop whatever is still queued, end the session, free it and exit without producing a final transcript. */
    fun requestAbort() {
        finishRequested = true
        abortRequested = true
        queue.clear()
        queue.offer(wake)
    }

    /** Blocks until the session has been freed and the worker thread has exited. Idempotent. */
    fun await() {
        done.await()
    }

    /** Number of chunks dropped because the recognizer fell behind. Diagnostics and tests. */
    val droppedChunks: Int get() = dropped

    private fun run() {
        try {
            while (true) {
                val item = queue.poll(POLL_MS, TimeUnit.MILLISECONDS)
                if (item != null && item !== wake) {
                    onEvents(engine.push(session, item as FloatArray))
                    continue
                }
                if (!finishRequested) continue
                // Finish was requested: the capture thread is already stopped, so push what is still queued
                // before ending the session. Nothing captured is lost by the queue itself.
                val next = queue.poll()
                if (next != null && next !== wake) {
                    onEvents(engine.push(session, next as FloatArray))
                    continue
                }
                break
            }
            if (!abortRequested) onEvents(engine.finish(session))
        } catch (t: Throwable) {
            failure = t
        } finally {
            // Runs on the worker thread: no push can be in flight here, so the session can be freed safely.
            runCatching { engine.freeSession(session) }.onFailure { log("freeSession failed", it) }
            runCatching { models.release(modelsHandle) }.onFailure { log("model release failed", it) }
            val error = failure
            if (error != null) runCatching { onFailure(error) }
            done.countDown()
        }
    }

    private companion object {
        const val POLL_MS = 20L
    }
}
