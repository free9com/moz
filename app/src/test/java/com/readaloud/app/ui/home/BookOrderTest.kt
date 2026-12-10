package com.readaloud.app.ui.home

import com.readaloud.app.data.db.BookEntity
import com.readaloud.app.data.db.PositionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class BookOrderTest {

    private fun book(id: String, createdAt: Long) = BookEntity(
        id = id,
        readerId = "reader",
        title = id,
        author = null,
        format = "txt",
        sourcePath = null,
        totalChars = 0,
        createdAt = createdAt,
    )

    private fun position(bookId: String, updatedAt: Long) = PositionEntity(
        readerId = "reader",
        bookId = bookId,
        chapterSeq = 0,
        paragraphSeq = 0,
        updatedAt = updatedAt,
    )

    @Test
    fun `books follow last reading time`() {
        val books = listOf(book("a", 1L), book("b", 2L), book("c", 3L))
        val positions = listOf(position("a", 10L), position("b", 30L))
        assertEquals(
            listOf("b", "a", "c"),
            BookOrder.byLastRead(books, positions).map { it.id },
        )
    }

    @Test
    fun `books without reading position fall back to creation time`() {
        val books = listOf(book("old", 1L), book("new", 5L))
        assertEquals(listOf("new", "old"), BookOrder.byLastRead(books, emptyList()).map { it.id })
    }
}
