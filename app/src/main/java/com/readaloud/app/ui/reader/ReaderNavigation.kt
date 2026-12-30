package com.readaloud.app.ui.reader

import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.PositionEntity
import com.readaloud.app.playback.PlaybackStatus
import com.readaloud.app.playback.PlaybackUiState

/** 阅读页目录选章与翻页的纯计算逻辑。 */
object ReaderNavigation {

    /** 屏幕三等分后某个点击位置对应的动作。 */
    enum class TapZone { PREVIOUS_PAGE, MENU, NEXT_PAGE }

    /** 上 1/3 向前翻页、中 1/3 唤出菜单、下 1/3 向后翻页。 */
    fun tapZone(y: Float, height: Int): TapZone {
        if (height <= 0) return TapZone.MENU
        return when {
            y < height / 3f -> TapZone.PREVIOUS_PAGE
            y < height * 2f / 3f -> TapZone.MENU
            else -> TapZone.NEXT_PAGE
        }
    }

    /** 当前朗读落点；没有有效朗读会话时返回 null。 */
    data class PlaybackTarget(val chapterSeq: Int, val paragraphSeq: Int)

    /**
     * 只跟随本书正在朗读的会话：IDLE/ERROR 没有会话；PAUSED 表示用户已暂停改阅读，
     * 再把它当作落点，翻章后就会从 ON_RESUME 把阅读页拽回原来的朗读章节/段落。
     */
    fun activePlaybackTarget(state: PlaybackUiState, bookId: String): PlaybackTarget? =
        if (state.bookId == bookId &&
            state.chapterSeq >= 0 &&
            state.currentParagraphSeq >= 0 &&
            state.status != PlaybackStatus.IDLE &&
            state.status != PlaybackStatus.ERROR &&
            state.status != PlaybackStatus.PAUSED
        ) {
            PlaybackTarget(state.chapterSeq, state.currentParagraphSeq)
        } else {
            null
        }

    /** [chapterDelta] != 0 表示跨章；[paragraphSeq] < 0 表示上一章末尾。 */
    data class Target(
        val chapterDelta: Int,
        val paragraphSeq: Int,
    )

    /** 目录选章落点：只有读过该章才续读，否则从头开始。 */
    fun paragraphSeqForChapter(position: PositionEntity?, chapterSeq: Int): Int =
        paragraphSeqForChapter(position?.takeIf { it.chapterSeq == chapterSeq }?.paragraphSeq)

    /** 章节进度落点：-1 表示上一章末尾；没读过则从第一段开始。 */
    fun paragraphSeqForChapter(savedParagraphSeq: Int?): Int = savedParagraphSeq ?: 0

    /**
     * 可视区最后一个段落的下标，计算下一页目标。
     * [lastClipped] 表示该段底部超出可视区、文字没显示全：此时落在原段落，
     * 翻页后让它完整显示在页首，不跳过任何文字。
     */
    fun nextPage(visibleLastIndex: Int, paragraphCount: Int, lastClipped: Boolean = false): Target {
        if (paragraphCount <= 0) return Target(chapterDelta = 1, paragraphSeq = 0)
        val lastIndex = visibleLastIndex.coerceIn(0, paragraphCount - 1)
        // 未显示完的段落先在下一页完整显示；即使它在章末，也不能带着半截文字提前跨章。
        if (lastClipped) return Target(chapterDelta = 0, paragraphSeq = lastIndex)
        return if (lastIndex >= paragraphCount - 1) {
            Target(chapterDelta = 1, paragraphSeq = 0)
        } else {
            Target(chapterDelta = 0, paragraphSeq = lastIndex + 1)
        }
    }

    /** 可视区第一个段落的下标，计算上一页目标。 */
    fun previousPage(visibleFirstIndex: Int, paragraphCount: Int): Target {
        if (paragraphCount <= 0) return Target(chapterDelta = -1, paragraphSeq = -1)
        return if (visibleFirstIndex <= 0) {
            Target(chapterDelta = -1, paragraphSeq = -1)
        } else {
            Target(chapterDelta = 0, paragraphSeq = visibleFirstIndex - 1)
        }
    }

    /** 目录弹层定位：当前章在目录中的下标；目录为空或当前章不在目录里时回到顶部。 */
    fun tocAnchorIndex(chapters: List<ChapterMeta>, currentSeq: Int): Int {
        val index = chapters.indexOfFirst { it.seq == currentSeq }
        return if (index >= 0) index else 0
    }

    /** 把保存的段落序号（含 -1 末尾哨兵）解析成合法段落下标。 */
    fun resolveParagraphSeq(paragraphSeq: Int, paragraphCount: Int): Int =
        if (paragraphSeq < 0) (paragraphCount - 1).coerceAtLeast(0)
        else paragraphSeq.coerceIn(0, (paragraphCount - 1).coerceAtLeast(0))

    /**
     * 亮屏/回到前台时可跟随的落点：正在朗读直接跟随；暂停态只有在存档仍停在
     * 暂停段落时才跟随（息屏期间自动暂停、播放已推进到别处），
     * 否则用户暂停后改去读别的章节，不会被 ON_RESUME 拽回旧朗读处。
     */
    fun resumePlaybackTarget(
        state: PlaybackUiState,
        bookId: String,
        savedChapterSeq: Int?,
        savedParagraphSeq: Int?,
    ): PlaybackTarget? {
        activePlaybackTarget(state, bookId)?.let { return it }
        if (state.status != PlaybackStatus.PAUSED || state.bookId != bookId) return null
        if (state.chapterSeq < 0 || state.currentParagraphSeq < 0) return null
        return if (savedChapterSeq == state.chapterSeq &&
            savedParagraphSeq == state.currentParagraphSeq
        ) {
            PlaybackTarget(state.chapterSeq, state.currentParagraphSeq)
        } else {
            null
        }
    }

    /** 进入章节的落点：优先跟随正在朗读的落点，否则用存档的本章进度。 */
    fun restoreParagraphSeq(
        live: PlaybackTarget?,
        savedParagraphSeq: Int?,
        paragraphCount: Int,
    ): Int = resolveParagraphSeq(live?.paragraphSeq ?: savedParagraphSeq ?: 0, paragraphCount)

    /** 可见项的最小信息；抽成纯数据便于翻页逻辑单测。 */
    data class VisibleItem(val index: Int, val offset: Int, val size: Int)

    /**
     * 剔除章末留白占位项，只保留正文段落。
     * 占位项的下标为 [paragraphCount]，它为的是让本章最后一段也能对齐到页首，
     * 不参与翻页目标与「是否显示完整」的判断。
     */
    fun bodyVisibleItems(items: List<VisibleItem>, paragraphCount: Int): List<VisibleItem> =
        items.filter { it.index in 0 until paragraphCount }

    /** 段落底部超出可视区底部即文字没显示全。 */
    fun isClipped(item: VisibleItem?, viewportEndOffset: Int): Boolean =
        item != null && item.offset + item.size > viewportEndOffset
}
