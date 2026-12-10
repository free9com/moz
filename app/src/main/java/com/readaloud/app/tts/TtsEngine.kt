package com.readaloud.app.tts

import com.readaloud.app.data.model.VoiceMode

/** Voice 参考信息（D8）：fixed_speaker 无参考；reference_clone 需音频 + 逐字一致的参考文本。 */
data class TtsVoiceRef(
    val mode: VoiceMode,
    val referenceAudioPath: String? = null,
    val referenceText: String? = null,
    /** 该音色使用的模型目录名；空值表示旧版默认模型。 */
    val modelId: String = "",
    /** fixed_speaker 模型的说话人编号。 */
    val speakerId: Int = 0,
)

/** 引擎输出：PCM16 单声道（默认）+ 原生采样率（D3：不重采样）。 */
data class TtsAudio(
    val pcm16: ByteArray,
    val sampleRate: Int,
    val channels: Int = 1,
) {
    val frameCount: Int get() = pcm16.size / (2 * channels)

    /** 时长一律用「实测 PCM 帧数 ÷ 采样率」（D3）。 */
    val durationSec: Double get() = frameCount.toDouble() / sampleRate
}

/**
 * 引擎适配层接口，语义对齐 PC 端 `server/tts/__init__.py` 的 TTSEngine：
 * 输入一段文本 + 可选参考音频，输出 PCM/WAV + 实测时长。
 */
interface TtsEngine {
    val engineId: String
    val modelId: String
    val sampleRate: Int
    val isReady: Boolean

    /** 加载模型 / 预热。幂等。 */
    suspend fun load(voice: TtsVoiceRef? = null)

    /** 合成一段文本（≤180 字合成片段由上层保证）。 */
    suspend fun synthesize(text: String, voice: TtsVoiceRef? = null): TtsAudio

    fun release()
}
