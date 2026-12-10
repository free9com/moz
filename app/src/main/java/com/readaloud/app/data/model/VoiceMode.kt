package com.readaloud.app.data.model

/**
 * Voice 的两种模式并存（03-target-architecture.md D8）：
 * - FIXED_SPEAKER：模型内置说话人（Kokoro / MeloTTS / VITS）；
 * - REFERENCE_CLONE：参考音频 + 匹配的参考文本（ZipVoice 一类）。
 */
enum class VoiceMode(val value: String) {
    FIXED_SPEAKER("fixed_speaker"),
    REFERENCE_CLONE("reference_clone"),
    ;

    companion object {
        fun from(value: String?): VoiceMode =
            entries.firstOrNull { it.value == value } ?: FIXED_SPEAKER
    }
}
