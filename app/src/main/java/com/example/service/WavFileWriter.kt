package com.example.service

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes standard uncompressed 16-bit PCM mono WAV audio files with accurate RIFF headers.
 */
class WavFileWriter(
    val file: File,
    private val sampleRate: Int = 16000,
    private val channels: Int = 1,
    private val bitsPerSample: Int = 16,
) : Closeable {

    private val raf: RandomAccessFile
    var dataBytesWritten: Long = 0L
        private set

    init {
        file.parentFile?.mkdirs()
        raf = RandomAccessFile(file, "rw")
        raf.setLength(0L)
        writeHeader(0L)
    }

    fun writePcm16(buffer: ShortArray, sampleCount: Int) {
        if (sampleCount <= 0) return
        val byteBuffer = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            byteBuffer.putShort(buffer[i])
        }
        val bytes = byteBuffer.array()
        raf.write(bytes)
        dataBytesWritten += bytes.size
    }

    private fun writeHeader(totalAudioLen: Long) {
        val totalDataLen = totalAudioLen + 36L
        val byteRate = (sampleRate * channels * bitsPerSample) / 8
        val blockAlign = (channels * bitsPerSample) / 8

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // AudioFormat = PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(totalAudioLen.toInt())
        }.array()

        raf.seek(0L)
        raf.write(header)
    }

    override fun close() {
        runCatching {
            writeHeader(dataBytesWritten)
            raf.close()
        }
    }
}
