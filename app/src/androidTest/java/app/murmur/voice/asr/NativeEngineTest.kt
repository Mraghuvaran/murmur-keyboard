package app.murmur.voice.asr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.murmur.voice.MurmurApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeEngineTest {
    @Test
    fun loadsBundledModelAndRunsSilence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val models = (context.applicationContext as MurmurApp).container.models
        models.initialize()
        val handle = models.load("en-ru-uk")
        assertTrue(handle != 0L)
        assertEquals(10, TinyAsrBridge.nativeVersion())
        val session = TinyAsrBridge.nativeNewSession(handle, "en", 1)
        assertTrue(session != 0L)
        try {
            TinyAsrBridge.nativePush(session, FloatArray(16_000))
            val result = TinyAsrBridge.nativeFinish(session)
            assertTrue(result.startsWith("["))
        } finally {
            TinyAsrBridge.nativeFreeSession(session)
            models.release()
        }
    }

    @Test
    fun sessionAcceptsPushOnlyBeforeFinishAndFinishIsIdempotent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val models = (context.applicationContext as MurmurApp).container.models
        models.initialize()
        // Pinned like a dictation does: a pinned handle must survive release() until the pin is dropped.
        val handle = models.acquire("en-ru-uk")
        assertTrue(handle != 0L)
        val session = TinyAsrBridge.nativeNewSession(handle, "en", 1)
        assertTrue(session != 0L)
        try {
            TinyAsrBridge.nativePush(session, FloatArray(1_600))
            val firstFinish = TinyAsrBridge.nativeFinish(session)
            assertTrue(firstFinish.startsWith("["))
            // After finish the session is final: later pushes and finishes report no events (tinyasr session.rs).
            assertEquals("[]", TinyAsrBridge.nativePush(session, FloatArray(1_600)))
            assertEquals("[]", TinyAsrBridge.nativeFinish(session))
        } finally {
            TinyAsrBridge.nativeFreeSession(session)
            models.releaseHandle(handle)
            models.release()
        }
    }
}
