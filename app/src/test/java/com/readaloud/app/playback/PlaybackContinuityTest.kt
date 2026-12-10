package com.readaloud.app.playback

import com.readaloud.app.data.db.ChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackContinuityTest {

    private val chapters = listOf(
        chapter(0),
        chapter(1),
        chapter(2),
    )

    private fun chapter(seq: Int) = ChapterMeta(
        id = "c$seq",
        bookId = "book",
        seq = seq,
        title = "第 $seq 章",
        charStart = seq * 100,
        charEnd = seq * 100 + 99,
    )

    @Test
    fun `next paragraph stays in current chapter`() {
        val step = PlaybackContinuity.next(chapters, 0, 1, 5)
        assertEquals(0, step.chapterSeq)
        assertEquals(2, step.paragraphSeq)
        assertFalse(step.atBookEnd)
    }

    @Test
    fun `next paragraph crosses into next chapter`() {
        val step = PlaybackContinuity.next(chapters, 0, 4, 5)
        assertEquals(1, step.chapterSeq)
        assertEquals(0, step.paragraphSeq)
        assertFalse(step.atBookEnd)
    }

    @Test
    fun `next paragraph marks book end at last chapter`() {
        val step = PlaybackContinuity.next(chapters, 2, 4, 5)
        assertTrue(step.atBookEnd)
    }

    @Test
    fun `previous paragraph crosses into previous chapter end`() {
        val step = PlaybackContinuity.previous(chapters, 2, 0)
        assertEquals(1, step.chapterSeq)
        assertEquals(-1, step.paragraphSeq)
        assertFalse(step.atBookStart)
    }

    @Test
    fun `previous paragraph marks book start at first chapter`() {
        val step = PlaybackContinuity.previous(chapters, 0, 0)
        assertTrue(step.atBookStart)
    }

    @Test
    fun `empty chapter is skipped when moving forward`() {
        val step = PlaybackContinuity.skipEmptyChapter(chapters, 0, forward = true)
        assertEquals(1, step.chapterSeq)
        assertEquals(0, step.paragraphSeq)
    }

    @Test
    fun `empty chapter is skipped when moving backward`() {
        val step = PlaybackContinuity.skipEmptyChapter(chapters, 2, forward = false)
        assertEquals(1, step.chapterSeq)
        assertEquals(-1, step.paragraphSeq)
    }

    @Test
    fun `skipping empty chapters stops at book end`() {
        val step = PlaybackContinuity.skipEmptyChapter(chapters, 2, forward = true)
        assertTrue(step.atBookEnd)
    }

    @Test
    fun `prefetch counts paragraphs needed from next chapter`() {
        assertEquals(3, PlaybackContinuity.prefetchAcrossChapters(5, 3, 4))
        assertEquals(0, PlaybackContinuity.prefetchAcrossChapters(5, 0, 2))
    }
}
