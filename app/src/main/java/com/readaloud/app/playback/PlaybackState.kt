package com.readaloud.app.playback

/** 朗读会话状态机（03-target-architecture.md 第四节）。 */
enum class PlaybackStatus {
    IDLE,
    PREPARING,
    PLAYING,
    PAUSED,
    BUFFERING,
    ERROR,
}

data class PlaybackUiState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val bookId: String? = null,
    val chapterId: String? = null,
    val chapterSeq: Int = -1,
    val currentParagraphId: String? = null,
    val currentParagraphSeq: Int = -1,
    val speed: Float = 1.0f,
    val atEnd: Boolean = false,
    val error: String? = null,
)
