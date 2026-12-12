package com.fastets.mobile

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/** Writes the placeholder audio (noise or silence) used instead of real speech. */
object PlaceholderAudio {
    fun write(file: File, mode: String, durationMs: Int, sampleRate: Int = 16000) {
        val frames = durationMs.coerceAtLeast(200) * sampleRate / 1000
        val data = ByteArray(frames * 2)
        if (mode == "noise") {
            val random = Random.Default
            for (index in 0 until frames) {
                val sample = random.nextInt(-1200, 1201)
                data[index * 2] = (sample and 0xFF).toByte()
                data[index * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
            }
        }
        FileOutputStream(file).use { output ->
            output.write(header(data.size, sampleRate))
            output.write(data)
        }
    }

    private fun header(dataSize: Int, sampleRate: Int): ByteArray {
        val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1.toShort())
        buffer.putShort(1.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2)
        buffer.putShort(2.toShort())
        buffer.putShort(16.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        return buffer.array()
    }
}
