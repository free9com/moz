package com.readaloud.app.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookParserTest {

    private fun resourceBytes(path: String): ByteArray =
        javaClass.getResourceAsStream(path)!!.use { it.readBytes() }

    @Test
    fun detectsChaptersAndKeepsGlobalOffsets() {
        val book = PlainTextBookParser.parse(resourceBytes("/fixtures/sample_basic.txt"), "sample_basic.txt")

        assertEquals("sample_basic", book.title)
        assertEquals(2, book.chapters.size)
        assertNotNull(book.chapters[0].title)
        assertTrue(book.chapters[0].title!!.contains("第一章"))
        assertTrue(book.chapters[1].title!!.contains("第二章"))

        // 章节区间必须单调不重叠。首章正文从标题行之后开始，charStart 通常 > 0。
        assertTrue(book.chapters[0].charStart > 0)
        assertTrue(book.chapters[0].charEnd <= book.chapters[1].charStart)

        // 章节内段落偏移必须落在章节区间内，且起始单调递增
        book.chapters.forEach { chapter ->
            val paragraphs = TextPipeline.splitParagraphs(chapter.text, chapter.charStart)
            var previousStart = chapter.charStart - 1
            paragraphs.forEach { paragraph ->
                assertTrue(paragraph.charStart >= chapter.charStart)
                assertTrue(paragraph.charEnd <= chapter.charEnd)
                assertTrue(paragraph.charStart > previousStart)
                previousStart = paragraph.charStart
            }
        }
    }

    @Test
    fun normalizesBomAndMixedLineBreaks() {
        val bytes = "\uFEFF第一章\n甲\r\n乙\r丙".toByteArray(Charsets.UTF_8)
        val book = PlainTextBookParser.parse(bytes, "sample.txt")

        assertEquals(1, book.chapters.size)
        assertEquals("甲\n乙\n丙", book.chapters[0].text)
        assertEquals("第一章\n甲\n乙\n丙".length, book.totalChars)
    }

    @Test
    fun parsesManyHeadings() {
        val text = buildString {
            repeat(1500) { append("第${it + 1}章 标题\n正文\n\n") }
        }

        val book = PlainTextBookParser.parseText(text, "many", null, "txt")

        assertEquals(1500, book.chapters.size)
        assertEquals("第1章 标题", book.chapters[0].title)
        assertEquals("第1500章 标题", book.chapters.last().title)
    }

    @Test
    fun parsesLargeTextWithinLimitedHeap() {
        val body = "a".repeat(12 * 1024 * 1024)
        val bytes = ("第一章\n" + body).toByteArray(Charsets.UTF_8)

        val book = PlainTextBookParser.parse(bytes, "large.txt")

        assertEquals(1, book.chapters.size)
        assertEquals(body.length, book.chapters[0].text.length)
    }
}
