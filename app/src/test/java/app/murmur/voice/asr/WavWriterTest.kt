package app.murmur.voice.asr

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun leShort(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)

    private fun leInt(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xff) or
            ((bytes[at + 1].toInt() and 0xff) shl 8) or
            ((bytes[at + 2].toInt() and 0xff) shl 16) or
            ((bytes[at + 3].toInt() and 0xff) shl 24)

    @Test
    fun writesAValid16kMonoPcm16HeaderAndPayload() {
        val file = temp.newFile("dictation.wav")
        val writer = WavWriter(file)
        writer.write(shortArrayOf(1, -1, 256, -256))
        writer.write(shortArrayOf(32767, -32768))
        writer.finish()

        val bytes = file.readBytes()
        assertEquals(44 + 12, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(36 + 12, leInt(bytes, 4))
        assertEquals(16, leInt(bytes, 16))
        assertEquals(1, leShort(bytes, 20)) // PCM
        assertEquals(1, leShort(bytes, 22)) // mono
        assertEquals(16_000, leInt(bytes, 24))
        assertEquals(32_000, leInt(bytes, 28)) // byte rate = sample rate * block align
        assertEquals(2, leShort(bytes, 32)) // block align
        assertEquals(16, leShort(bytes, 34)) // bits per sample
        assertEquals(12, leInt(bytes, 40))
        assertEquals(1, leShort(bytes, 44))
        assertEquals(0xFFFF, leShort(bytes, 46))
        assertEquals(256, leShort(bytes, 48))
        assertEquals(0xFF00, leShort(bytes, 50))
        assertEquals(0x7FFF, leShort(bytes, 52))
        assertEquals(0x8000, leShort(bytes, 54))
    }

    @Test
    fun partialWritesUpdateTheDataSizeToTheSamplesActuallyWritten() {
        val file = temp.newFile("partial.wav")
        val writer = WavWriter(file)
        writer.write(shortArrayOf(1, 2, 3, 4), count = 2)
        writer.finish()
        val bytes = file.readBytes()
        assertEquals(44 + 4, bytes.size)
        assertEquals(36 + 4, leInt(bytes, 4))
        assertEquals(4, leInt(bytes, 40))
        assertEquals(1, leShort(bytes, 44))
        assertEquals(2, leShort(bytes, 46))
    }

    @Test
    fun abortClosesTheFileWithoutFinalisingTheHeader() {
        val file = temp.newFile("aborted.wav")
        val writer = WavWriter(file)
        writer.write(shortArrayOf(1, 2))
        writer.abort()
        val bytes = file.readBytes()
        assertEquals(44 + 4, bytes.size)
        assertEquals(36, leInt(bytes, 4))
        assertEquals(0, leInt(bytes, 40))
    }
}
