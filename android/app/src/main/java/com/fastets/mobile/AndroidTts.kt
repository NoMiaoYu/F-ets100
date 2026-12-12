package com.fastets.mobile

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import java.util.UUID

class AndroidTts(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private var engine: TextToSpeech? = null

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            ready.complete(status == TextToSpeech.SUCCESS)
        }
    }

    suspend fun synthesize(text: String, target: File, wpm: Int = 150) {
        val tts = engine ?: throw EtsException("系统 TTS 初始化失败")
        val ok = withTimeout(15_000) { ready.await() }
        if (!ok) throw EtsException("系统没有可用的 TTS 引擎（可在系统设置里安装文字转语音引擎）")
        val language = tts.setLanguage(Locale.US)
        if (language == TextToSpeech.LANG_MISSING_DATA ||
            language == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            throw EtsException("系统 TTS 缺少英语语音，请在系统设置里安装英文语音")
        }
        tts.setSpeechRate((wpm.coerceIn(80, 220) / 150f))
        tts.setPitch(1f)

        val id = "fastets-${UUID.randomUUID()}"
        val done = CompletableDeferred<Unit>()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                done.complete(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                done.completeExceptionally(EtsException("系统 TTS 合成失败"))
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                done.completeExceptionally(EtsException("系统 TTS 合成失败：$errorCode"))
            }
        })
        target.parentFile?.mkdirs()
        val result = tts.synthesizeToFile(text, Bundle(), target, id)
        if (result != TextToSpeech.SUCCESS) {
            throw EtsException("系统 TTS 无法写入音频文件")
        }
        withTimeout(30_000) { done.await() }
        if (!target.exists() || target.length() < 128) {
            throw EtsException("系统 TTS 生成的音频为空")
        }
    }

    fun close() {
        try {
            engine?.stop()
            engine?.shutdown()
        } catch (ignored: Exception) {
        }
        engine = null
    }
}

object WavInfo {
    fun durationMs(file: File): Long {
        if (!file.exists() || file.length() < 44) return 0
        val bytes = file.readBytes()
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return 0
        var offset = 12
        var sampleRate = 0
        var channels = 0
        var bits = 0
        var dataSize = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = le32(bytes, offset + 4)
            val body = offset + 8
            when (id) {
                "fmt " -> {
                    channels = le16(bytes, body + 2)
                    sampleRate = le32(bytes, body + 4)
                    bits = le16(bytes, body + 14)
                }
                "data" -> {
                    dataSize = size
                    break
                }
            }
            offset = body + size + (size and 1)
        }
        if (sampleRate <= 0 || channels <= 0 || bits <= 0) return 0
        val bytesPerSecond = sampleRate * channels * (bits / 8)
        if (bytesPerSecond <= 0) return 0
        return dataSize.toLong() * 1000 / bytesPerSecond
    }

    private fun le16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

    private fun le32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
}
