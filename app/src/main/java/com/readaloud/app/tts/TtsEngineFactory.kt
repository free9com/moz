package com.readaloud.app.tts

import android.content.Context

/** 只用 Android 系统 TextToSpeech 合成朗读音频。 */
object TtsEngineFactory {

    fun create(context: Context): TtsEngine = SystemTtsEngine(context)
}
