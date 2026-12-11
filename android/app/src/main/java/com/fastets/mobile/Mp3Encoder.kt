package com.fastets.mobile

import com.naman14.androidlame.AndroidLame
import com.naman14.androidlame.LameBuilder
import com.naman14.androidlame.WaveReader
import java.io.File
import java.io.FileOutputStream

object Mp3Encoder {
    fun encode(wav: File, mp3: File) {
        val reader = WaveReader(wav)
        var lame: AndroidLame? = null
        try {
            reader.openWave()
            val channels = reader.channels
            val sampleRate = reader.sampleRate
            if (channels != 1 && channels != 2) {
                throw EtsException("不支持的 TTS 声道数：$channels")
            }
            val builder = LameBuilder()
                .setInSampleRate(sampleRate)
                .setOutSampleRate(sampleRate)
                .setOutChannels(channels)
                .setOutBitrate(64)
                .setQuality(5)
                .setMode(
                    if (channels == 1) LameBuilder.Mode.MONO else LameBuilder.Mode.JSTEREO
                )
            lame = builder.build()
            val pcm = ShortArray(8192)
            val right = ShortArray(8192)
            val encoded = ByteArray(16384)
            FileOutputStream(mp3).use { output ->
                while (true) {
                    val count = if (channels == 1) {
                        reader.read(pcm, pcm.size)
                    } else {
                        reader.read(pcm, right, pcm.size)
                    }
                    if (count <= 0) break
                    val size = if (channels == 1) {
                        lame.encodeBufferInterLeaved(pcm, count, encoded)
                    } else {
                        lame.encode(pcm, right, count, encoded)
                    }
                    if (size > 0) output.write(encoded, 0, size)
                }
                val tail = lame.flush(encoded)
                if (tail > 0) output.write(encoded, 0, tail)
            }
        } finally {
            try {
                lame?.close()
            } catch (ignored: Exception) {
            }
            try {
                reader.closeWaveFile()
            } catch (ignored: Exception) {
            }
        }
        if (!mp3.exists() || mp3.length() < 256) {
            throw EtsException("MP3 编码结果为空")
        }
    }
}
