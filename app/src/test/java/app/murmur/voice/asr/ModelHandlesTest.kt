package app.murmur.voice.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for the ref-counting that keeps native models alive while a dictation is pinned to them. */
class ModelHandlesTest {
    private val freed = mutableListOf<Long>()
    private val handles = ModelHandles { freed += it }

    @Test
    fun retiringAnUnpinnedModelFreesIt() {
        handles.install("en-ru-uk", 11L)
        assertEquals(11L, handles.loadedHandle("en-ru-uk"))
        assertTrue(freed.isEmpty())
        handles.retire()
        assertEquals(listOf(11L), freed)
        assertEquals(0, handles.liveHandles())
        assertEquals(0L, handles.loadedHandle("en-ru-uk"))
    }

    @Test
    fun aPinnedModelIsNotFreedUntilTheLastPinIsReleased() {
        handles.install("en-ru-uk", 11L)
        assertEquals(11L, handles.pin("en-ru-uk"))
        handles.retire()
        assertTrue("pinned model must not be freed while a session may still use it", freed.isEmpty())
        assertEquals(1, handles.liveHandles())
        handles.release(11L)
        assertEquals(listOf(11L), freed)
        assertEquals(0, handles.liveHandles())
    }

    @Test
    fun switchingModelsWhilePinnedDefersTheFreeOfTheOldHandle() {
        handles.install("a", 1L)
        assertEquals(1L, handles.pin("a"))
        handles.install("b", 2L)
        assertTrue(freed.isEmpty())
        assertEquals(2L, handles.loadedHandle("b"))
        assertEquals(0L, handles.loadedHandle("a"))
        handles.release(1L)
        assertEquals(listOf(1L), freed)
        handles.retire()
        assertEquals(listOf(1L, 2L), freed)
        assertEquals(0, handles.liveHandles())
    }

    @Test
    fun releasingAnUnretiredPinKeepsTheModelCached() {
        handles.install("a", 1L)
        handles.pin("a")
        handles.release(1L)
        assertTrue(freed.isEmpty())
        assertEquals(1L, handles.loadedHandle("a"))
        assertEquals(0, handles.pins())
        handles.retire()
        assertEquals(listOf(1L), freed)
    }

    @Test
    fun doubleReleaseAndUnknownHandlesNeverFreeTwice() {
        handles.install("a", 1L)
        handles.pin("a")
        handles.retire()
        handles.release(1L)
        handles.release(1L)
        handles.release(99L)
        assertEquals(listOf(1L), freed)
        assertEquals(0, handles.liveHandles())
    }

    @Test
    fun pinRefusesTheWrongIdAndRetiredHandlesCannotBeRepinned() {
        handles.install("a", 1L)
        assertEquals(0L, handles.pin("b"))
        assertEquals(1L, handles.pin("a"))
        handles.retire()
        assertEquals(0L, handles.pin("a"))
        handles.release(1L)
        assertEquals(listOf(1L), freed)
    }

    @Test
    fun retireWithAnotherIdIsANoOp() {
        handles.install("a", 1L)
        handles.retire("b")
        assertEquals(1L, handles.loadedHandle("a"))
        assertTrue(freed.isEmpty())
        handles.retire("a")
        assertEquals(listOf(1L), freed)
    }

    @Test
    fun twoPinsRequireTwoReleases() {
        handles.install("a", 1L)
        assertEquals(1L, handles.pin("a"))
        assertEquals(1L, handles.pin("a"))
        assertEquals(2, handles.pins())
        handles.retire()
        handles.release(1L)
        assertTrue(freed.isEmpty())
        handles.release(1L)
        assertEquals(listOf(1L), freed)
    }
}
