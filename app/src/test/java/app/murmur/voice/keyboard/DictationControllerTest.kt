@file:OptIn(ExperimentalCoroutinesApi::class)

package app.murmur.voice.keyboard

import app.murmur.voice.asr.AsrEngine
import app.murmur.voice.asr.AudioReadException
import app.murmur.voice.asr.AudioRecorder
import app.murmur.voice.asr.ModelGate
import app.murmur.voice.asr.ModelLease
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private fun commitJson(text: String): String =
    """[{"type":"commit","words":[{"text":"$text","start":0,"end":1}]}]"""

private fun awaitLatch(latch: CountDownLatch, what: String) {
    assertTrue("timed out waiting for $what", latch.await(5, TimeUnit.SECONDS))
}

/**
 * Fake [AsrEngine] that records every call and flags any overlap between push/finish/free. In production the
 * controller's single inference thread makes such an overlap impossible; these tests pin that down.
 */
private class FakeEngine : AsrEngine {
    private val lock = Any()
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val pushedSizes: MutableList<Int> = Collections.synchronizedList(mutableListOf())
    var pushInFlight = false
    var finishInFlight = false
    var violations = 0
    var sessionsCreated = 0
    var openSessions = 0
    var finishCount = 0
    var freeCount = 0
    var newSessionFailure: Throwable? = null
    var pushFailure: Throwable? = null
    var finishFailure: Throwable? = null
    var pushEntered: CountDownLatch? = null
    var pushGate: CountDownLatch? = null
    var freeLatch: CountDownLatch? = null
    var finishEvents: String = commitJson("done")
    var eventsFor: (Int) -> String = { n -> commitJson("w$n") }
    private var pushIndex = 0

    override fun newSession(models: Long, language: String, beam: Int): Long {
        synchronized(lock) {
            newSessionFailure?.let { throw it }
            sessionsCreated++
            openSessions++
            calls += "newSession"
            return SESSION_ID
        }
    }

    override fun push(session: Long, pcm: FloatArray): String {
        pushEntered?.countDown()
        synchronized(lock) {
            calls += "push"
            if (finishInFlight) violations++
            pushInFlight = true
        }
        try {
            pushGate?.await(5, TimeUnit.SECONDS)
            val index = synchronized(lock) {
                pushFailure?.let { throw it }
                pushedSizes += pcm.size
                ++pushIndex
            }
            return eventsFor(index)
        } finally {
            synchronized(lock) { pushInFlight = false }
        }
    }

    override fun finish(session: Long): String {
        synchronized(lock) {
            calls += "finish"
            if (pushInFlight) violations++
            finishInFlight = true
            finishCount++
        }
        try {
            val failure = synchronized(lock) { finishFailure }
            failure?.let { throw it }
            return finishEvents
        } finally {
            synchronized(lock) { finishInFlight = false }
        }
    }

    override fun freeSession(session: Long) {
        synchronized(lock) {
            calls += "free"
            if (pushInFlight || finishInFlight) violations++
            freeCount++
            openSessions--
        }
        freeLatch?.countDown()
    }

    companion object {
        const val SESSION_ID = 7L
    }
}

private class FakeRecorder : AudioRecorder {
    private val lock = Any()
    var starts = 0
    var stops = 0
    var aborts = 0
    var running = false
    var startFailure: Throwable? = null
    private var onLevel: ((Float) -> Unit)? = null
    private var onAudio: ((FloatArray) -> Unit)? = null
    private var onError: ((Throwable) -> Unit)? = null

    override fun start(onLevel: (Float) -> Unit, onAudio: (FloatArray) -> Unit, onError: (Throwable) -> Unit) {
        synchronized(lock) {
            startFailure?.let { throw it }
            starts++
            running = true
            this.onLevel = onLevel
            this.onAudio = onAudio
            this.onError = onError
        }
    }

    override fun stop() {
        synchronized(lock) {
            stops++
            running = false
            onAudio = null
            onLevel = null
        }
    }

    override fun abort() {
        synchronized(lock) {
            aborts++
            running = false
            onAudio = null
            onLevel = null
        }
    }

    /** Simulates the capture thread delivering one chunk. */
    fun emit(samples: Int = 1600) {
        val callback = synchronized(lock) { onAudio }
        checkNotNull(callback) { "no active capture" }.invoke(FloatArray(samples) { 0.1f })
    }

    fun failCapture(error: Throwable) {
        val callback = synchronized(lock) { onError }
        checkNotNull(callback) { "no active capture" }.invoke(error)
    }

    fun level(value: Float) {
        val callback = synchronized(lock) { onLevel }
        checkNotNull(callback) { "no active capture" }.invoke(value)
    }
}

private class FakeModels : ModelGate {
    private val lock = Any()
    val acquired: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    val released: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    var acquireGate: CompletableDeferred<Unit>? = null
    var failure: Throwable? = null
    private var next = 100L

    override suspend fun acquire(language: String): ModelLease {
        acquireGate?.await()
        failure?.let { throw it }
        val handle = synchronized(lock) { next++ }
        acquired += handle
        return ModelLease(handle, language)
    }

    override fun release(handle: Long) {
        released += handle
    }
}

private class FakeUi : DictationUi {
    data class Dictation(val preview: String, val active: Boolean, val processing: Boolean)

    val dictations: MutableList<Dictation> = Collections.synchronizedList(mutableListOf())
    val errors: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val amplitudes: MutableList<Float> = Collections.synchronizedList(mutableListOf())

    override fun setDictation(preview: String, active: Boolean, processing: Boolean) {
        dictations += Dictation(preview, active, processing)
    }

    override fun amplitude(level: Float) {
        amplitudes += level
    }

    override fun showError(message: String) {
        errors += message
    }

    fun last(): Dictation = synchronized(dictations) { dictations.last() }
}

/**
 * Wires a controller to fakes. The controller's scope runs on the test scheduler so `advance()` drives all
 * coroutine work; the capture thread is the test thread (FakeRecorder callbacks), the inference thread is the
 * controller's real worker thread.
 */
private class Harness(
    private val testScope: TestScope,
    ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
) {
    val engine = FakeEngine()
    val recorder = FakeRecorder()
    val models = FakeModels()
    val ui = FakeUi()
    val committed: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
    var haptics = 0
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScope.testScheduler))
    val controller = DictationController(
        engine = engine,
        recorder = recorder,
        models = models,
        ui = ui,
        scope = scope,
        ioDispatcher = ioDispatcher,
        language = { "en" },
        onCommit = { text -> committed += text },
        onHaptic = { haptics++ },
        log = { _, _ -> },
        event = { events += it },
    )

    /** Runs every task scheduled on the test scheduler, including delayed ones. */
    fun advance() {
        testScope.testScheduler.advanceUntilIdle()
    }

    /** Runs only the tasks that are due now (no virtual time passes). */
    fun runCurrent() {
        testScope.testScheduler.runCurrent()
    }

    fun advanceTime(ms: Long) {
        testScope.testScheduler.advanceTimeBy(ms)
        testScope.testScheduler.runCurrent()
    }

    /** Advances the scheduler until [condition] holds, tolerating posts from the real worker thread. */
    fun advanceUntil(message: String, timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < deadline) {
            testScope.testScheduler.advanceUntilIdle()
            if (condition()) return
            Thread.sleep(5)
        }
        testScope.testScheduler.advanceUntilIdle()
        assertTrue(message, condition())
    }
}

private fun withRealIo(block: (CoroutineDispatcher) -> Unit) {
    val executor = Executors.newSingleThreadExecutor()
    try {
        block(executor.asCoroutineDispatcher())
    } finally {
        executor.shutdownNow()
    }
}

class DictationControllerTest {

    @Test
    fun pressThenReleaseCommitsTheTranscriptAndReleasesEverything() = runTest {
        val h = Harness(this)
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.RECORDING, h.controller.state)
        assertEquals(1, h.recorder.starts)
        assertEquals(1, h.engine.sessionsCreated)
        assertEquals(FakeUi.Dictation("", true, false), h.ui.last())

        h.recorder.emit()
        h.recorder.emit(800)
        h.recorder.level(0.25f)
        h.advanceUntil("preview should show both chunks") { h.ui.dictations.any { it.preview == "w1 w2" } }
        assertEquals(listOf(0.25f), h.ui.amplitudes.toList())

        h.controller.onMicUp()
        h.advanceUntil("commit") { h.committed.size == 1 }
        h.advance()

        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(listOf("w1 w2 done"), h.committed.toList())
        assertEquals(1, h.recorder.stops)
        assertEquals(1, h.engine.finishCount)
        assertEquals(1, h.engine.freeCount)
        assertEquals(0, h.engine.openSessions)
        assertEquals(listOf(1600, 800), h.engine.pushedSizes.toList())
        assertEquals(listOf("newSession", "push", "push", "finish", "free"), h.engine.calls.toList())
        assertEquals(0, h.engine.violations)
        assertEquals(listOf(100L), h.models.released.toList())
        assertEquals(listOf("w1 w2"), h.ui.dictations.filter { it.active && it.processing }.map { it.preview })
        assertEquals(FakeUi.Dictation("", false, false), h.ui.last())
        assertEquals(2, h.haptics)
    }

    @Test
    fun releaseBeforeModelReadyCreatesNoSessionAndReleasesThePinnedModel() = runTest {
        val h = Harness(this)
        h.models.acquireGate = CompletableDeferred()
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.STARTING, h.controller.state)
        // Busy state, never "listening": nothing is captured before the recorder actually runs.
        assertEquals(FakeUi.Dictation("", false, true), h.ui.last())
        assertEquals(0, h.recorder.starts)

        h.controller.onMicUp()
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(FakeUi.Dictation("", false, false), h.ui.last())

        h.models.acquireGate!!.complete(Unit)
        h.advance()

        assertEquals(0, h.engine.sessionsCreated)
        assertEquals(0, h.recorder.starts)
        assertEquals(1, h.models.acquired.size)
        assertEquals(listOf(100L), h.models.released.toList())
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(0, h.committed.size)
    }

    @Test
    fun doubleMicDownIsIgnored() = runTest {
        val h = Harness(this)
        h.controller.onMicDown()
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.RECORDING, h.controller.state)
        assertEquals(1, h.engine.sessionsCreated)
        assertEquals(1, h.recorder.starts)
        assertEquals(1, h.models.acquired.size)
        assertEquals(1, h.engine.calls.count { it == "newSession" })
    }

    @Test
    fun modelLoadFailureShowsTheErrorAndAllowsARetry() = runTest {
        val h = Harness(this)
        h.models.failure = IllegalStateException("Install this language pack in Murmur settings first.")
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(listOf("Install this language pack in Murmur settings first."), h.ui.errors.toList())
        assertEquals(0, h.recorder.starts)
        assertEquals(0, h.engine.sessionsCreated)
        assertTrue(h.models.released.isEmpty())

        h.models.failure = null
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.RECORDING, h.controller.state)
    }

    @Test
    fun newSessionFailureShowsTheErrorAndReleasesThePinnedModel() = runTest {
        val h = Harness(this)
        h.engine.newSessionFailure = IllegalStateException("Could not start recognition: unsupported language")
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(listOf("Could not start recognition: unsupported language"), h.ui.errors.toList())
        assertEquals(listOf(100L), h.models.released.toList())
        assertEquals(0, h.recorder.starts)
        assertEquals(1, h.models.acquired.size)
    }

    @Test
    fun microphoneOpenFailureShowsTheErrorAndFreesTheSessionAndModel() = runTest {
        val h = Harness(this, Dispatchers.Unconfined)
        h.recorder.startFailure = IllegalStateException("The microphone could not be opened.")
        h.engine.freeLatch = CountDownLatch(1)
        h.controller.onMicDown()
        h.advance()
        awaitLatch(h.engine.freeLatch!!, "session to be freed")
        h.advance()
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(listOf("The microphone could not be opened."), h.ui.errors.toList())
        assertEquals(1, h.engine.freeCount)
        assertEquals(0, h.engine.openSessions)
        assertEquals(listOf(100L), h.models.released.toList())
        assertEquals(0, h.recorder.starts)
        assertTrue("the recorder is released on failure", h.recorder.aborts >= 1)
    }

    @Test
    fun audioCallbackErrorReleasesTheMicrophoneAndTheSession() = runTest {
        val h = Harness(this)
        h.engine.freeLatch = CountDownLatch(1)
        h.controller.onMicDown()
        h.advance()
        h.recorder.emit()
        h.recorder.failCapture(AudioReadException(-6))
        h.advanceUntil("controller should return to idle") { h.controller.state == DictationState.IDLE }
        awaitLatch(h.engine.freeLatch!!, "session to be freed")
        h.advance()

        assertEquals(listOf("Microphone read failed: audio device disconnected (-6)"), h.ui.errors.toList())
        assertTrue("the microphone must be released after a capture error", h.recorder.aborts >= 1)
        assertEquals(1, h.engine.freeCount)
        assertEquals(0, h.engine.openSessions)
        assertEquals(0, h.engine.finishCount)
        assertEquals(0, h.committed.size)
        assertEquals(listOf(100L), h.models.released.toList())
    }

    @Test
    fun pushFailureReleasesTheMicrophoneAndFreesTheSessionWithoutCommitting() = runTest {
        val h = Harness(this)
        h.engine.pushFailure = IllegalStateException("recognizer exploded")
        h.engine.freeLatch = CountDownLatch(1)
        h.controller.onMicDown()
        h.advance()
        h.recorder.emit()
        h.advanceUntil("controller should return to idle") { h.controller.state == DictationState.IDLE }
        awaitLatch(h.engine.freeLatch!!, "session to be freed")
        h.advance()

        assertEquals(listOf("recognizer exploded"), h.ui.errors.toList())
        assertTrue("the microphone must be released when inference fails", h.recorder.aborts >= 1)
        assertEquals(1, h.engine.freeCount)
        assertEquals(0, h.engine.openSessions)
        assertEquals(0, h.engine.finishCount)
        assertEquals(0, h.committed.size)
        assertEquals(listOf(100L), h.models.released.toList())
    }

    @Test
    fun finishFailureReportsTheErrorAndReleasesTheMicrophone() = runTest {
        // Real IO dispatcher so the worker's failure report reaches the main dispatcher before the finish
        // coroutine resumes, exactly like Dispatchers.IO + Main in production.
        withRealIo { io ->
            val h = Harness(this, io)
            h.engine.finishFailure = IllegalStateException("finish exploded")
            h.controller.onMicDown()
            h.advanceUntil("recording") { h.controller.state == DictationState.RECORDING }
            h.recorder.emit()
            h.advanceUntil("first chunk pushed") { h.engine.pushedSizes.size == 1 }
            h.controller.onMicUp()
            h.advanceUntil("error reported") { h.ui.errors.isNotEmpty() && h.controller.state == DictationState.IDLE }
            h.advance()

            assertEquals(listOf("finish exploded"), h.ui.errors.toList())
            assertEquals(0, h.committed.size)
            assertEquals(1, h.engine.freeCount)
            assertEquals(0, h.engine.openSessions)
            assertTrue(h.recorder.stops >= 1)
            assertEquals(listOf(100L), h.models.released.toList())
        }
    }

    @Test
    fun cancelWhileRecordingReleasesTheMicrophoneFreesTheSessionAndCommitsNothing() = runTest {
        val h = Harness(this)
        h.engine.freeLatch = CountDownLatch(1)
        h.controller.onMicDown()
        h.advance()
        h.recorder.emit()
        h.advanceUntil("preview") { h.ui.dictations.any { it.preview == "w1" } }

        h.controller.cancel()
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(1, h.recorder.aborts)
        assertEquals(FakeUi.Dictation("", false, false), h.ui.last())

        awaitLatch(h.engine.freeLatch!!, "session to be freed after cancel")
        h.advance()
        assertEquals(1, h.engine.freeCount)
        assertEquals(0, h.engine.openSessions)
        assertEquals(0, h.engine.finishCount)
        assertEquals(0, h.committed.size)
        assertEquals(listOf(100L), h.models.released.toList())

        // Cancelling again must not free twice; re-aborting the (already released) recorder is a harmless no-op.
        h.controller.cancel()
        h.advance()
        assertEquals(1, h.engine.freeCount)
        assertTrue(h.recorder.aborts >= 1)
    }

    @Test
    fun cancelDuringFinishSkipsTheCommitAndFreesOnlyAfterTheInFlightPushReturns() = runTest {
        withRealIo { io ->
            val h = Harness(this, io)
            h.engine.pushEntered = CountDownLatch(1)
            h.engine.pushGate = CountDownLatch(1)
            h.engine.freeLatch = CountDownLatch(1)
            h.controller.onMicDown()
            h.advanceUntil("recording") { h.controller.state == DictationState.RECORDING }
            h.recorder.emit()
            awaitLatch(h.engine.pushEntered!!, "first push to start")
            h.controller.onMicUp()
            h.advance()
            assertEquals(DictationState.FINISHING, h.controller.state)

            h.controller.cancel()
            assertEquals(DictationState.IDLE, h.controller.state)
            assertEquals(FakeUi.Dictation("", false, false), h.ui.last())
            // The push is still blocked on the worker thread, so nothing may have been freed yet.
            assertEquals(0, h.engine.freeCount)
            assertEquals(0, h.engine.finishCount)
            assertEquals(0, h.engine.violations)
            assertTrue("capture is stopped by the finish path or by cancel", h.recorder.stops + h.recorder.aborts >= 1)

            h.engine.pushGate!!.countDown()
            awaitLatch(h.engine.freeLatch!!, "session to be freed after the push returned")
            h.advance()
            assertEquals(1, h.engine.freeCount)
            assertEquals(0, h.engine.openSessions)
            assertEquals("aborted before finish", 0, h.engine.finishCount)
            assertEquals(0, h.engine.violations)
            assertEquals(0, h.committed.size)
            assertEquals(DictationState.IDLE, h.controller.state)
            assertEquals(listOf(100L), h.models.released.toList())
        }
    }

    @Test
    fun pressWhileFinishingIsIgnored() = runTest {
        withRealIo { io ->
            val h = Harness(this, io)
            h.engine.pushEntered = CountDownLatch(1)
            h.engine.pushGate = CountDownLatch(1)
            h.engine.freeLatch = CountDownLatch(1)
            h.controller.onMicDown()
            h.advanceUntil("recording") { h.controller.state == DictationState.RECORDING }
            h.recorder.emit()
            awaitLatch(h.engine.pushEntered!!, "first push to start")
            h.controller.onMicUp()
            h.advance()
            assertEquals(DictationState.FINISHING, h.controller.state)

            h.controller.onMicDown()
            h.advance()
            assertEquals(DictationState.FINISHING, h.controller.state)
            assertEquals(1, h.engine.sessionsCreated)
            assertEquals(1, h.recorder.starts)
            assertEquals(1, h.models.acquired.size)

            h.engine.pushGate!!.countDown()
            awaitLatch(h.engine.freeLatch!!, "session to be freed")
            h.advanceUntil("commit") { h.committed.size == 1 }
            assertEquals(listOf("w1 done"), h.committed.toList())
            assertEquals(DictationState.IDLE, h.controller.state)
            assertEquals(0, h.engine.violations)
        }
    }

    @Test
    fun finishWaitsForCaptureToStopAndForTheQueuedAudioToDrain() = runTest {
        withRealIo { io ->
            val h = Harness(this, io)
            h.engine.pushEntered = CountDownLatch(1)
            h.engine.pushGate = CountDownLatch(1)
            h.engine.freeLatch = CountDownLatch(1)
            h.controller.onMicDown()
            h.advanceUntil("recording") { h.controller.state == DictationState.RECORDING }
            h.recorder.emit()
            awaitLatch(h.engine.pushEntered!!, "first push to start")
            // These two are enqueued while the worker is blocked in the first push: the capture thread
            // (this test thread) must not block on the recognizer.
            h.recorder.emit()
            h.recorder.emit(800)

            h.controller.onMicUp()
            h.advance()
            assertEquals(DictationState.FINISHING, h.controller.state)
            h.advanceUntil("finish path should stop capture first") { h.recorder.stops >= 1 }
            // Still blocked inside the first push: finish must not have run and nothing may be freed.
            assertEquals(0, h.engine.finishCount)
            assertEquals(0, h.engine.freeCount)
            assertEquals(0, h.engine.violations)

            h.engine.pushGate!!.countDown()
            awaitLatch(h.engine.freeLatch!!, "worker to drain and free")
            h.advanceUntil("commit") { h.committed.size == 1 }
            h.advance()

            assertEquals(listOf("w1 w2 w3 done"), h.committed.toList())
            assertEquals(listOf(1600, 1600, 800), h.engine.pushedSizes.toList())
            assertEquals(listOf("newSession", "push", "push", "push", "finish", "free"), h.engine.calls.toList())
            assertEquals(0, h.engine.violations)
            assertEquals(0, h.engine.openSessions)
            assertEquals(DictationState.IDLE, h.controller.state)
            assertEquals(listOf(100L), h.models.released.toList())

            // A late preview from audio-thread/inference work must never flip "Finishing" back to "Listening".
            val finishingShownAt = h.ui.dictations.indexOfFirst { it.active && it.processing }
            assertTrue("the finishing state was never shown", finishingShownAt >= 0)
            assertTrue(
                "a stale preview overwrote the finishing state: ${h.ui.dictations}",
                h.ui.dictations.drop(finishingShownAt + 1).none { it.active && !it.processing },
            )
            assertEquals(FakeUi.Dictation("", false, false), h.ui.last())
        }
    }

    @Test
    fun finishWithNoSpeechResetsWithoutCommitting() = runTest {
        val h = Harness(this)
        h.engine.eventsFor = { "[]" }
        h.engine.finishEvents = "[]"
        h.controller.onMicDown()
        h.advance()
        h.recorder.emit()
        h.advanceUntil("chunk pushed") { h.engine.pushedSizes.size == 1 }
        h.controller.onMicUp()
        h.advanceUntil("idle") { h.controller.state == DictationState.IDLE }
        h.advance()
        assertEquals(0, h.committed.size)
        assertEquals(FakeUi.Dictation("", false, false), h.ui.last())
        assertEquals(1, h.engine.freeCount)
        assertEquals(0, h.engine.openSessions)
    }

    @Test
    fun aNewDictationStartedInsideThePreviewWindowIsNotBlankedByTheOldReset() = runTest {
        val h = Harness(this)
        h.controller.onMicDown()
        h.advance()
        h.recorder.emit()
        h.advanceUntil("preview") { h.ui.dictations.any { it.preview == "w1" } }
        h.controller.onMicUp()
        h.runCurrent()
        assertEquals(listOf("w1 done"), h.committed.toList())
        assertEquals(DictationState.IDLE, h.controller.state)

        // Less than the 900 ms preview delay later, the user starts dictating again.
        h.advanceTime(100)
        h.controller.onMicDown()
        h.advance()
        assertEquals(DictationState.RECORDING, h.controller.state)
        assertEquals(FakeUi.Dictation("", true, false), h.ui.last())

        // By now the old delayed reset would have fired; it must not blank the live dictation.
        h.advanceTime(1_000)
        h.advance()
        assertEquals(FakeUi.Dictation("", true, false), h.ui.last())
        assertEquals(DictationState.RECORDING, h.controller.state)
    }

    @Test
    fun restoreUiReappliesTheActiveDictationState() = runTest {
        val h = Harness(this)
        h.controller.restoreUi()
        assertEquals(FakeUi.Dictation("", false, false), h.ui.last())

        h.controller.onMicDown()
        h.advance()
        h.controller.restoreUi()
        assertEquals(FakeUi.Dictation("", true, false), h.ui.last())

        h.recorder.emit()
        h.advanceUntil("preview") { h.ui.dictations.any { it.preview == "w1" } }
        h.controller.restoreUi()
        assertEquals(FakeUi.Dictation("w1", true, false), h.ui.last())

        h.controller.cancel()
        h.advance()
        h.controller.restoreUi()
        assertEquals(FakeUi.Dictation("", false, false), h.ui.last())
    }

    @Test
    fun cancelBeforeAnythingStartedIsANoOp() = runTest {
        val h = Harness(this)
        h.controller.cancel()
        h.controller.onMicUp()
        h.advance()
        assertEquals(DictationState.IDLE, h.controller.state)
        assertEquals(0, h.recorder.starts)
        assertEquals(0, h.engine.sessionsCreated)
        assertEquals(0, h.committed.size)
    }
}
