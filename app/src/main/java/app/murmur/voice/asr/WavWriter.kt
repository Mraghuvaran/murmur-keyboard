package app.murmur.voice.asr

import java.io.File
import java.io.RandomAccessFile

class WavWriter(file: File) {
    private val raf = RandomAccessFile(file, "rw")
    private var bytes = 0

    init {
        raf.setLength(0)
        writeHeader()
    }

    @Synchronized
    fun write(samples: ShortArray, count: Int = samples.size) {
        val buffer = ByteArray(count * 2)
        for (i in 0 until count) {
            buffer[i * 2] = (samples[i].toInt() and 0xff).toByte()
            buffer[i * 2 + 1] = (samples[i].toInt() shr 8).toByte()
        }
        raf.write(buffer)
        bytes += buffer.size
    }

    @Synchronized
    fun finish() {
        raf.seek(4)
        raf.writeIntLe(36 + bytes)
        raf.seek(40)
        raf.writeIntLe(bytes)
        raf.close()
    }

    fun abort() { raf.close() }

    private fun writeHeader() {
        raf.writeBytes("RIFF"); raf.writeIntLe(36); raf.writeBytes("WAVE")
        raf.writeBytes("fmt "); raf.writeIntLe(16); raf.writeShortLe(1); raf.writeShortLe(1)
        raf.writeIntLe(SAMPLE_RATE); raf.writeIntLe(SAMPLE_RATE * 2); raf.writeShortLe(2); raf.writeShortLe(16)
        raf.writeBytes("data"); raf.writeIntLe(0)
    }

    private fun RandomAccessFile.writeIntLe(value: Int) {
        write(value and 0xff); write((value shr 8) and 0xff); write((value shr 16) and 0xff); write((value shr 24) and 0xff)
    }

    private fun RandomAccessFile.writeShortLe(value: Int) {
        write(value and 0xff); write((value shr 8) and 0xff)
    }

    companion object { const val SAMPLE_RATE = 16_000 }
}
