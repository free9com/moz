package com.readaloud.app.playback

import com.readaloud.app.data.db.ChapterMeta

/**
 * 跨章朗读的落点计算（纯 Kotlin，不依赖 Android）。
 * [paragraphSeq] = -1 表示上一章末尾。
 */
object PlaybackContinuity {

    data class Step(
        val chapterSeq: Int,
        val paragraphSeq: Int,
        val atBookEnd: Boolean = false,
        val atBookStart: Boolean = false,
    )

    fun nextChapter(chapters: List<ChapterMeta>, fromSeq: Int): ChapterMeta? =
        chapters.filter { it.seq > fromSeq }.minByOrNull { it.seq }

    fun previousChapter(chapters: List<ChapterMeta>, fromSeq: Int): ChapterMeta? =
        chapters.filter { it.seq < fromSeq }.maxByOrNull { it.seq }

    fun next(
        chapters: List<ChapterMeta>,
        currentChapterSeq: Int,
        currentParagraphSeq: Int,
        currentParagraphCount: Int,
    ): Step {
        if (currentParagraphSeq + 1 < currentParagraphCount) {
            return Step(currentChapterSeq, currentParagraphSeq + 1)
        }
        val next = nextChapter(chapters, currentChapterSeq)
            ?: return Step(currentChapterSeq, currentParagraphSeq, atBookEnd = true)
        return Step(next.seq, 0)
    }

    fun previous(
        chapters: List<ChapterMeta>,
        currentChapterSeq: Int,
        currentParagraphSeq: Int,
    ): Step {
        if (currentParagraphSeq > 0) {
            return Step(currentChapterSeq, currentParagraphSeq - 1)
        }
        val previous = previousChapter(chapters, currentChapterSeq)
            ?: return Step(currentChapterSeq, 0, atBookStart = true)
        return Step(previous.seq, -1)
    }

    /** 跨章遇到空章时的下一跳；forward=true 向后，false 向前。 */
    fun skipEmptyChapter(chapters: List<ChapterMeta>, seq: Int, forward: Boolean): Step {
        val next = if (forward) nextChapter(chapters, seq) else previousChapter(chapters, seq)
        return when {
            next == null && forward -> Step(seq, 0, atBookEnd = true)
            next == null -> Step(seq, 0, atBookStart = true)
            forward -> Step(next.seq, 0)
            else -> Step(next.seq, -1)
        }
    }

    /** 当前章结束后还需要预取几段，跨到下一章。 */
    fun prefetchAcrossChapters(
        currentParagraphCount: Int,
        currentParagraphSeq: Int,
        ahead: Int,
    ): Int {
        val remaining = currentParagraphCount - 1 - currentParagraphSeq
        return (ahead - remaining).coerceAtLeast(0)
    }
}
