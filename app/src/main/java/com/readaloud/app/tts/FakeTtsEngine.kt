package com.readaloud.app.tts

/**
 * 无模型时的占位引擎：按字数生成等长静音 PCM。
 *
 * 用途：
 * - 未接入 sherpa-onnx（默认构建）时，让整条链路（切分 → 合成 → 落盘 → manifest → 播放）
 *   可以端到端跑通，用于验证段落对齐、跳转、听读切换等 UI/调度逻辑。
 * - 不是最终音质，P5 的音质验收必须用真实引擎。
 */
class FakeTtsEngine(
    override val sampleRate: Int = 24_000,
) : TtsEngine {

    override val engineId: String = "fake"
    override val modelId: String = "silence-v1"

    @Volatile
    private var ready = false

    override val isReady: Boolean get() = ready

    override suspend fun load(voice: TtsVoiceRef?) {
        ready = true
    }

    override suspend fun synthesize(text: String, voice: TtsVoiceRef?): TtsAudio {
        if (!ready) load(voice)
        val chars = text.count { !it.isWhitespace() }.coerceAtLeast(1)
        // 中文朗读约 5–6 字/秒；给一点下限避免极短段落时长为 0。
        val seconds = (chars * 0.16).coerceIn(0.4, 12.0)
        val frames = (seconds * sampleRate).toInt()
        val pcm = ByteArray(frames * 2) // 16-bit 静音
        return TtsAudio(pcm16 = pcm, sampleRate = sampleRate)
    }

    override fun release() {
        ready = false
    }
}
