package com.readaloud.app.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 使用 Android 系统 TextToSpeech 合成中文语音。
 *
 * 系统 TTS 只能输出 wav 文件，这里转成 [TtsAudio] 后复用现有的
 * 切分 → 缓存 → ExoPlayer 播放链路；不依赖模型下载，也不依赖 sherpa-onnx。
 */
class SystemTtsEngine(context: Context) : TtsEngine {

    override val engineId: String = "android-system-tts"
    override val modelId: String = "system-zh-CN"
    override val sampleRate: Int = 16_000

    private val appContext = context.applicationContext
    private val initResult = CompletableDeferred<Unit>()
    private val pending = ConcurrentHashMap<String, Pending>()
    private val seq = AtomicLong()

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    override val isReady: Boolean get() = ready

    private data class Pending(
        val file: File,
        val continuation: CancellableContinuation<File>,
    )

    override suspend fun load(voice: TtsVoiceRef?) {
        if (ready) return
        val engine = tts ?: createEngine().also { tts = it }
        initResult.await()
        val languageResult = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
            languageResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            throw IllegalStateException("系统 TTS 不支持中文，请在系统设置中安装中文语音数据")
        }
        ready = true
    }

    override suspend fun synthesize(text: String, voice: TtsVoiceRef?): TtsAudio {
        load(voice)
        val engine = tts ?: error("系统 TTS 未初始化")
        val utteranceId = "readaloud-${seq.incrementAndGet()}"
        val wav = File(appContext.cacheDir, "tts-$utteranceId.wav")

        return suspendCancellableCoroutine { continuation ->
            pending[utteranceId] = Pending(wav, continuation)
            continuation.invokeOnCancellation {
                pending.remove(utteranceId)
                engine.stop()
                wav.delete()
            }

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val result = engine.synthesizeToFile(text, params, wav, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                pending.remove(utteranceId)
                continuation.resumeWithException(
                    IllegalStateException("系统 TTS 合成请求失败：$result")
                )
            }
        }.let { generated ->
            try {
                WavUtil.readPcm16(generated)
            } finally {
                generated.delete()
            }
        }
    }

    override fun release() {
        val error = IllegalStateException("系统 TTS 已释放")
        pending.values.forEach { it.continuation.resumeWithException(error) }
        pending.clear()
        tts?.shutdown()
        tts = null
        ready = false
    }

    private fun createEngine(): TextToSpeech = TextToSpeech(appContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            initResult.complete(Unit)
        } else {
            initResult.completeExceptionally(
                IllegalStateException("系统 TTS 初始化失败：$status")
            )
        }
    }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) = finish(utteranceId, null)

            override fun onError(utteranceId: String?) =
                finish(utteranceId, IllegalStateException("系统 TTS 合成失败"))
        })
    }

    private fun finish(utteranceId: String?, error: Throwable?) {
        val item = utteranceId?.let { pending.remove(it) } ?: return
        if (!item.continuation.isActive) return
        if (error == null) {
            item.continuation.resume(item.file)
        } else {
            item.continuation.resumeWithException(error)
        }
    }
}
