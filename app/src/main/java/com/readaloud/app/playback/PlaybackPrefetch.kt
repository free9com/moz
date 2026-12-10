package com.readaloud.app.playback

import com.readaloud.app.data.db.ParagraphEntity

/** 为流畅朗读选择当前段之后需要提前合成的段落。 */
object PlaybackPrefetch {

    fun nextParagraphs(
        paragraphs: List<ParagraphEntity>,
        fromSeq: Int,
        ahead: Int,
    ): List<ParagraphEntity> {
        if (ahead <= 0 || fromSeq < 0 || fromSeq >= paragraphs.lastIndex) return emptyList()
        val end = minOf(paragraphs.size, fromSeq + 1 + ahead)
        return paragraphs.subList(fromSeq + 1, end)
    }
}
