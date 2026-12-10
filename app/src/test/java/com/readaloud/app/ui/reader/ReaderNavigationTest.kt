package com.readaloud.app.ui.reader

import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.PositionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderNavigationTest {

    private fun position(chapterSeq: Int, paragraphSeq: Int) = PositionEntity(
        readerId = "reader",
        bookId = "book",
        chapterSeq = chapterSeq,
        paragraphSeq = paragraphSeq,
        updatedAt = 1L,
    )

    private fun chapter(seq: Int) = ChapterMeta(
        id = "chapter-$seq",
        bookId = "book",
        seq = seq,
        title = "第 ${seq + 1} 章",
        charStart = 0,
        charEnd = 0,
    )

    @Test
    fun `saved position is used when chapter matches`() {
        assertEquals(7, ReaderNavigation.paragraphSeqForChapter(position(2, 7), 2))
    }

    @Test
    fun `saved position is ignored for another chapter`() {
        assertEquals(0, ReaderNavigation.paragraphSeqForChapter(position(2, 7), 3))
        assertEquals(0, ReaderNavigation.paragraphSeqForChapter(null, 2))
    }

    @Test
    fun `chapter progress keeps last paragraph sentinel`() {
        assertEquals(-1, ReaderNavigation.paragraphSeqForChapter(-1))
        assertEquals(7, ReaderNavigation.paragraphSeqForChapter(7))
        assertEquals(0, ReaderNavigation.paragraphSeqForChapter(null))
    }

    @Test
    fun `next page moves past the last visible paragraph`() {
        val target = ReaderNavigation.nextPage(visibleLastIndex = 4, paragraphCount = 10)
        assertEquals(0, target.chapterDelta)
        assertEquals(5, target.paragraphSeq)
    }

    @Test
    fun `next page crosses to next chapter at chapter end`() {
        val target = ReaderNavigation.nextPage(visibleLastIndex = 9, paragraphCount = 10)
        assertEquals(1, target.chapterDelta)
        assertEquals(0, target.paragraphSeq)

        val footer = ReaderNavigation.nextPage(visibleLastIndex = 10, paragraphCount = 10)
        assertEquals(1, footer.chapterDelta)
        assertEquals(0, footer.paragraphSeq)
    }

    @Test
    fun `previous page moves before the first visible paragraph`() {
        val target = ReaderNavigation.previousPage(visibleFirstIndex = 5, paragraphCount = 10)
        assertEquals(0, target.chapterDelta)
        assertEquals(4, target.paragraphSeq)
    }

    @Test
    fun `previous page crosses to previous chapter at chapter start`() {
        val target = ReaderNavigation.previousPage(visibleFirstIndex = 0, paragraphCount = 10)
        assertEquals(-1, target.chapterDelta)
        assertEquals(-1, target.paragraphSeq)
    }

    @Test
    fun `negative paragraph seq resolves to last paragraph`() {
        assertEquals(9, ReaderNavigation.resolveParagraphSeq(-1, 10))
        assertEquals(3, ReaderNavigation.resolveParagraphSeq(3, 10))
        assertEquals(9, ReaderNavigation.resolveParagraphSeq(99, 10))
    }

    @Test
    fun `toc anchors at the current chapter index`() {
        val chapters = (0 until 5).map { chapter(it) }
        assertEquals(0, ReaderNavigation.tocAnchorIndex(chapters, currentSeq = 0))
        assertEquals(3, ReaderNavigation.tocAnchorIndex(chapters, currentSeq = 3))
        assertEquals(4, ReaderNavigation.tocAnchorIndex(chapters, currentSeq = 4))
    }

    @Test
    fun `toc falls back to top when the current chapter is missing`() {
        val chapters = (0 until 3).map { chapter(it) }
        assertEquals(0, ReaderNavigation.tocAnchorIndex(chapters, currentSeq = 9))
        assertEquals(0, ReaderNavigation.tocAnchorIndex(emptyList(), currentSeq = 2))
    }
}
