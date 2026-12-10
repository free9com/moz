package com.readaloud.app.ui.reader

import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.PositionEntity

/** 阅读页目录选章与翻页的纯计算逻辑。 */
object ReaderNavigation {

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

    /** 可视区最后一个段落的下标，计算下一页目标。 */
    fun nextPage(visibleLastIndex: Int, paragraphCount: Int): Target {
        if (paragraphCount <= 0) return Target(chapterDelta = 1, paragraphSeq = 0)
        return if (visibleLastIndex >= paragraphCount - 1) {
            Target(chapterDelta = 1, paragraphSeq = 0)
        } else {
            Target(chapterDelta = 0, paragraphSeq = visibleLastIndex + 1)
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
}
