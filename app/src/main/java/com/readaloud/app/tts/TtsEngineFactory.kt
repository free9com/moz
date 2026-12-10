package com.readaloud.app.tts

import android.content.Context
import java.io.File

/**
 * 引擎装配入口。
 *
 * 优先使用端侧 sherpa-onnx（随 `-PenableSherpa=true` 构建），
 * 不需要系统 TTS 引擎或网络；不可用时回退到系统 TextToSpeech。
 */
object TtsEngineFactory {

    const val SHERPA_ENGINE_CLASS = "com.readaloud.app.sherpa.SherpaOnnxTtsEngine"

    fun create(context: Context, modelsDir: File): TtsEngine {
        val sherpa = runCatching {
            val clazz = Class.forName(SHERPA_ENGINE_CLASS)
            val ctor = clazz.getConstructor(Context::class.java, File::class.java)
            ctor.newInstance(context.applicationContext, modelsDir) as TtsEngine
        }.getOrNull()
        return sherpa ?: SystemTtsEngine(context)
    }
}
