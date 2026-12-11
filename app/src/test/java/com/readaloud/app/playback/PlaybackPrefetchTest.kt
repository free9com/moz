package com.readaloud.app.playback

import com.readaloud.app.data.db.ParagraphEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPrefetchTest {

    private fun paragraph(seq: Int) = ParagraphEntity(
        id = "p$seq",
        chapterId = "c1",
        seq = seq,
        charStart = seq * 10,
        charEnd = seq * 10 + 9,
        text = "段落$seq",
    )

    private val paragraphs = (0..4).map { paragraph(it) }

    @Test
    fun `next paragraphs are taken after current index`() {
        assertEquals(
            listOf(paragraphs[2], paragraphs[3]),
            PlaybackPrefetch.nextParagraphs(paragraphs, fromSeq = 1, ahead = 2),
        )
    }

    @Test
    fun `prefetch stops at chapter end`() {
        assertEquals(
            listOf(paragraphs[4]),
            PlaybackPrefetch.nextParagraphs(paragraphs, fromSeq = 3, ahead = 4),
        )
        assertEquals(
            emptyList<ParagraphEntity>(),
            PlaybackPrefetch.nextParagraphs(paragraphs, fromSeq = 4, ahead = 2),
        )
    }

    @Test
    fun `prefetch at least one paragraph keeps playback smooth`() {
        assertEquals(
            listOf(paragraphs[1]),
            PlaybackPrefetch.nextParagraphs(paragraphs, fromSeq = 0, ahead = 1),
        )
    }

    @Test
    fun `character offset maps to bounded seek fraction`() {
        assertEquals(0f, paragraphSeekFraction(0, 100), 0f)
        assertEquals(0.25f, paragraphSeekFraction(25, 100), 0f)
        assertEquals(0.99f, paragraphSeekFraction(100, 100), 0f)
        assertEquals(0f, paragraphSeekFraction(5, 0), 0f)
    }
}
