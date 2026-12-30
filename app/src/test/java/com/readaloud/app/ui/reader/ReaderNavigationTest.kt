package com.readaloud.app.ui.reader

import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.PositionEntity
import com.readaloud.app.playback.PlaybackStatus
import com.readaloud.app.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `clipped paragraph stays as next page target so it fully displays`() {
        val target = ReaderNavigation.nextPage(visibleLastIndex = 4, paragraphCount = 10, lastClipped = true)
        assertEquals(0, target.chapterDelta)
        assertEquals(4, target.paragraphSeq)
    }

    @Test
    fun `clipped last paragraph does not cross chapter early`() {
        val target = ReaderNavigation.nextPage(visibleLastIndex = 9, paragraphCount = 10, lastClipped = true)
        assertEquals(0, target.chapterDelta)
        assertEquals(9, target.paragraphSeq)

        // 完整显示后再翻页才进入下一章，章节之间不丢字。
        val afterReveal = ReaderNavigation.nextPage(visibleLastIndex = 9, paragraphCount = 10)
        assertEquals(1, afterReveal.chapterDelta)
        assertEquals(0, afterReveal.paragraphSeq)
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

    @Test
    fun `screen is split into three equal tap zones`() {
        assertEquals(
            ReaderNavigation.TapZone.PREVIOUS_PAGE,
            ReaderNavigation.tapZone(y = 99f, height = 300),
        )
        assertEquals(
            ReaderNavigation.TapZone.MENU,
            ReaderNavigation.tapZone(y = 100f, height = 300),
        )
        assertEquals(
            ReaderNavigation.TapZone.MENU,
            ReaderNavigation.tapZone(y = 199f, height = 300),
        )
        assertEquals(
            ReaderNavigation.TapZone.NEXT_PAGE,
            ReaderNavigation.tapZone(y = 200f, height = 300),
        )
        assertEquals(ReaderNavigation.TapZone.MENU, ReaderNavigation.tapZone(0f, 0))
    }

    @Test
    fun `active playback target follows only live reading of this book`() {
        val state = PlaybackUiState(
            status = PlaybackStatus.PLAYING,
            bookId = "book",
            chapterId = "chapter-2",
            chapterSeq = 2,
            currentParagraphSeq = 7,
        )
        assertEquals(
            ReaderNavigation.PlaybackTarget(chapterSeq = 2, paragraphSeq = 7),
            ReaderNavigation.activePlaybackTarget(state, bookId = "book"),
        )
        assertNull(ReaderNavigation.activePlaybackTarget(state, bookId = "other"))
        assertNull(
            ReaderNavigation.activePlaybackTarget(
                state.copy(status = PlaybackStatus.IDLE),
                bookId = "book",
            ),
        )
        assertNull(
            ReaderNavigation.activePlaybackTarget(
                state.copy(status = PlaybackStatus.ERROR),
                bookId = "book",
            ),
        )
        assertNull(
            ReaderNavigation.activePlaybackTarget(
                state.copy(currentParagraphSeq = -1),
                bookId = "book",
            ),
        )
    }

    @Test
    fun `paused playback is not followed back into the reading page`() {
        // 用户暂停后改为阅读：播放器仍停在朗读段落，但不应再把阅读页拽回该段落/章节。
        val paused = PlaybackUiState(
            status = PlaybackStatus.PAUSED,
            bookId = "book",
            chapterId = "chapter-2",
            chapterSeq = 2,
            currentParagraphSeq = 6,
        )
        assertNull(ReaderNavigation.activePlaybackTarget(paused, bookId = "book"))
    }

    @Test
    fun `resume follows paused playback only when bookmarks still point at it`() {
        val paused = PlaybackUiState(
            status = PlaybackStatus.PAUSED,
            bookId = "book",
            chapterId = "chapter-5",
            chapterSeq = 5,
            currentParagraphSeq = 20,
        )
        assertEquals(
            ReaderNavigation.PlaybackTarget(5, 20),
            ReaderNavigation.resumePlaybackTarget(paused, "book", 5, 20),
        )
        // 用户暂停后已改读别处：存档不再等于暂停落点，不拽回。
        assertNull(ReaderNavigation.resumePlaybackTarget(paused, "book", 3, 10))
    }

    @Test
    fun `restore prefers live playback target over saved progress`() {
        val live = ReaderNavigation.PlaybackTarget(chapterSeq = 3, paragraphSeq = 12)
        assertEquals(12, ReaderNavigation.restoreParagraphSeq(live, savedParagraphSeq = 4, paragraphCount = 20))
        assertEquals(4, ReaderNavigation.restoreParagraphSeq(null, savedParagraphSeq = 4, paragraphCount = 20))
        assertEquals(0, ReaderNavigation.restoreParagraphSeq(null, savedParagraphSeq = null, paragraphCount = 20))
        assertEquals(19, ReaderNavigation.restoreParagraphSeq(null, savedParagraphSeq = -1, paragraphCount = 20))
    }

    @Test
    fun `chapter end spacer is excluded from visible paragraphs`() {
        val visible = listOf(
            ReaderNavigation.VisibleItem(index = 8, offset = 0, size = 200),
            ReaderNavigation.VisibleItem(index = 9, offset = 200, size = 200),
            ReaderNavigation.VisibleItem(index = 10, offset = 400, size = 2000),
        )
        val body = ReaderNavigation.bodyVisibleItems(visible, paragraphCount = 10)
        assertEquals(listOf(visible[0], visible[1]), body)
        assertFalse(ReaderNavigation.isClipped(body.lastOrNull(), viewportEndOffset = 400))
        assertTrue(
            ReaderNavigation.isClipped(
                ReaderNavigation.VisibleItem(4, offset = 100, size = 350),
                viewportEndOffset = 400,
            ),
        )
    }
}
