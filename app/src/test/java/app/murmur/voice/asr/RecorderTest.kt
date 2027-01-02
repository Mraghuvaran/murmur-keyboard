package app.murmur.voice.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** One scripted `read` result for [ScriptedSource]. */
private sealed interface Step
private data class Samples(val values: ShortArray) : Step
private data class Failure(val code: Int) : Step
private data class Thrown(val error: Throwable) : Step
private object Block : Step

/** Scripted [PcmSource] for the pump/recorder tests: each `read` consumes the next step. */
private class ScriptedSource(private val script: List<Step>) : PcmSource {
    val reads = AtomicInteger(0)
    val closes = AtomicInteger(0)
    val stops = AtomicInteger(0)
    private val entered = CountDownLatch(1)
    private val release = CountDownLatch(1)

    fun awaitBlocked() {
        assertTrue("read was not reached", entered.await(3, TimeUnit.SECONDS))
    }

    override fun read(buffer: ShortArray, count: Int): Int {
        val index = reads.getAndIncrement()
        val step = script.getOrNull(index) ?: return -3
        return when (step) {
            is Samples -> {
                val n = minOf(count, step.values.size)
                step.values.copyInto(buffer, endIndex = n)
                n
            }
            is Failure -> step.code
            is Thrown -> throw step.error
            Block -> {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                -3
            }
        }
    }

    override fun stop() {
        stops.incrementAndGet()
        release.countDown()
    }

    override fun close() {
        closes.incrementAndGet()
        release.countDown()
    }
}

private fun awaitTrue(message: String, timeoutMs: Long = 3_000, condition: () -> Boolean) {
    val deadline = System.nanoTime() + timeoutMs * 1_000_000
    while (System.nanoTime() < deadline) {
        if (condition()) return
        Thread.sleep(5)
    }
    assertTrue(message, condition())
}

class RecorderTest {
    private fun recorderFor(source: ScriptedSource) = Recorder(sourceFactory = { source }, log = { _, _ -> })

    @Test
    fun startThenStopJoinsTheReaderAndReleasesTheSource() {
        val source = ScriptedSource(listOf(Block))
        val recorder = recorderFor(source)
        recorder.start({}, {}, {})
        source.awaitBlocked()
        recorder.stop()
        assertEquals(1, source.closes.get())
        assertTrue("source.stop() must be used to unblock the read", source.stops.get() >= 1)
        // Idempotent: a second stop/abort must not touch the released microphone again.
        recorder.stop()
        recorder.abort()
        assertEquals(1, source.closes.get())
    }

    @Test
    fun negativeReadIsReportedWithItsCodeAndReleasesTheMicrophone() {
        val source = ScriptedSource(listOf(Failure(-6)))
        val errors = CopyOnWriteArrayList<Throwable>()
        val reported = CountDownLatch(1)
        val recorder = recorderFor(source)
        recorder.start({}, {}, { error ->
            errors += error
            reported.countDown()
        })
        assertTrue("no error reported", reported.await(3, TimeUnit.SECONDS))
        awaitTrue("source was not closed after the read error") { source.closes.get() == 1 }
        assertEquals(1, errors.size)
        val error = errors[0]
        assertTrue(error is AudioReadException)
        assertEquals(-6, (error as AudioReadException).code)
        assertTrue(error.message!!.contains("Microphone read failed"))
        recorder.stop()
        assertEquals(1, source.closes.get())
    }

    @Test
    fun exceptionFromTheAudioCallbackIsReportedAndReleasesTheMicrophone() {
        val source = ScriptedSource(listOf(Samples(ShortArray(1600) { 1000 })))
        val errors = CopyOnWriteArrayList<Throwable>()
        val reported = CountDownLatch(1)
        val recorder = recorderFor(source)
        recorder.start({}, { throw IOException("push blew up") }, { error ->
            errors += error
            reported.countDown()
        })
        assertTrue("no error reported", reported.await(3, TimeUnit.SECONDS))
        awaitTrue("source was not closed after the callback failure") { source.closes.get() == 1 }
        assertEquals(1, errors.size)
        assertTrue(errors[0] is IOException)
        recorder.abort()
        assertEquals(1, source.closes.get())
    }

    @Test
    fun microphoneOpenFailurePropagatesAndLeavesNothingOpen() {
        val recorder = Recorder(sourceFactory = { error("The microphone could not be opened.") }, log = { _, _ -> })
        val failure = assertThrows(IllegalStateException::class.java) { recorder.start({}, {}, {}) }
        assertEquals("The microphone could not be opened.", failure.message)
        recorder.abort() // no active capture: must be a safe no-op
        recorder.stop()
    }

    @Test
    fun startingAgainReleasesThePreviousCaptureFirst() {
        val first = ScriptedSource(listOf(Block))
        val second = ScriptedSource(listOf(Block))
        val sources = ArrayDeque(listOf(first, second))
        val recorder = Recorder(sourceFactory = { sources.removeFirst() }, log = { _, _ -> })
        recorder.start({}, {}, {})
        first.awaitBlocked()
        recorder.start({}, {}, {})
        second.awaitBlocked()
        assertEquals("the previous microphone must be released before a new capture starts", 1, first.closes.get())
        recorder.stop()
        assertEquals(1, second.closes.get())
    }

    @Test
    fun concurrentStopAndAbortReleaseTheMicrophoneExactlyOnce() {
        val source = ScriptedSource(listOf(Block))
        val recorder = recorderFor(source)
        recorder.start({}, {}, {})
        source.awaitBlocked()
        val go = CountDownLatch(1)
        val threads = List(2) { index ->
            Thread {
                go.await()
                if (index == 0) recorder.stop() else recorder.abort()
            }.also { it.start() }
        }
        go.countDown()
        threads.forEach { it.join(5_000) }
        assertTrue("stop()/abort() callers should have returned", threads.none { it.isAlive })
        assertEquals(1, source.closes.get())
    }
}

class AudioPumpTest {
    private fun pump(
        source: PcmSource,
        running: () -> Boolean,
        onLevel: (Float) -> Unit = {},
        onAudio: (FloatArray) -> Unit = {},
        onError: (Throwable) -> Unit = {},
    ) = AudioPump(
        source = source,
        chunkSamples = 1600,
        isRunning = running,
        onLevel = onLevel,
        onAudio = onAudio,
        onError = onError,
    )

    @Test
    fun convertsPcm16ToFloatAndReportsTheLevel() {
        val source = ScriptedSource(listOf(Samples(ShortArray(1600) { 16384 })))
        var running = true
        val chunks = mutableListOf<FloatArray>()
        val levels = mutableListOf<Float>()
        val errors = mutableListOf<Throwable>()
        pump(source, { running }, onLevel = { levels += it }, onAudio = { chunks += it; running = false }, onError = { errors += it }).run()
        assertEquals(1, chunks.size)
        assertEquals(1600, chunks[0].size)
        assertEquals(0.5f, chunks[0][0], 1e-6f)
        assertEquals(listOf(0.5f), levels)
        assertTrue(errors.isEmpty())
        assertEquals(1, source.reads.get())
        assertEquals(1, source.closes.get())
    }

    @Test
    fun shortReadDeliversOnlyTheSamplesRead() {
        val source = ScriptedSource(listOf(Samples(ShortArray(800) { -32768 })))
        var running = true
        val chunks = mutableListOf<FloatArray>()
        pump(source, { running }, onAudio = { chunks += it; running = false }).run()
        assertEquals(1, chunks.size)
        assertEquals(800, chunks[0].size)
        assertEquals(-1f, chunks[0][0], 1e-6f)
    }

    @Test
    fun negativeReadIsReportedAndStopsTheLoopInsteadOfSpinning() {
        val source = ScriptedSource(listOf(Failure(-6)))
        val errors = mutableListOf<Throwable>()
        pump(source, { true }, onError = { errors += it }).run()
        assertEquals(1, errors.size)
        assertEquals(-6, (errors[0] as AudioReadException).code)
        assertEquals("the loop must stop after a read error", 1, source.reads.get())
        assertEquals(1, source.closes.get())
    }

    @Test
    fun zeroReadIsNotAnError() {
        val source = ScriptedSource(listOf(Samples(ShortArray(0)), Samples(ShortArray(1600))))
        var running = true
        val chunks = mutableListOf<FloatArray>()
        val errors = mutableListOf<Throwable>()
        pump(source, { running }, onAudio = { chunks += it; running = false }, onError = { errors += it }).run()
        assertTrue(errors.isEmpty())
        assertEquals(1, chunks.size)
        assertEquals(2, source.reads.get())
    }

    @Test
    fun exceptionFromTheAudioCallbackIsReportedAndTheSourceIsClosed() {
        val source = ScriptedSource(listOf(Samples(ShortArray(1600))))
        val errors = mutableListOf<Throwable>()
        pump(source, { true }, onAudio = { throw IOException("boom") }, onError = { errors += it }).run()
        assertEquals(1, errors.size)
        assertTrue(errors[0] is IOException)
        assertEquals(1, source.reads.get())
        assertEquals(1, source.closes.get())
    }

    @Test
    fun aStopRequestSuppressesTheUnblockedReadAsAnError() {
        val source = ScriptedSource(listOf(Block))
        var running = true
        val errors = mutableListOf<Throwable>()
        val pump = pump(source, { running }, onError = { errors += it })
        val thread = Thread { pump.run() }.also { it.start() }
        source.awaitBlocked()
        running = false
        source.stop()
        thread.join(3_000)
        assertFalse("the pump thread must exit once the read is unblocked", thread.isAlive)
        assertTrue("shutdown must not report the unblocked read as an error", errors.isEmpty())
        assertEquals(1, source.closes.get())
    }
}
