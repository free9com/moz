package com.readaloud.app.util

import com.readaloud.app.data.db.ExitPointEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ExitPointHistoryTest {

    private fun point(id: String, updatedAt: Long, bookId: String = "book") = ExitPointEntity(
        id = id,
        readerId = "reader",
        bookId = bookId,
        chapterSeq = 0,
        paragraphSeq = 0,
        updatedAt = updatedAt,
    )

    @Test
    fun `keeps three newest exit points per book`() {
        val points = listOf(
            point("a-oldest", 1L, "a"),
            point("a-second", 2L, "a"),
            point("a-third", 3L, "a"),
            point("a-newest", 4L, "a"),
            point("b-oldest", 1L, "b"),
            point("b-second", 2L, "b"),
            point("b-third", 3L, "b"),
            point("b-newest", 4L, "b"),
        )
        assertEquals(
            setOf("a-oldest", "b-oldest"),
            ExitPointHistory.prune(points).map { it.id }.toSet(),
        )
    }

    @Test
    fun `keeps everything when each book has three or fewer`() {
        val points = listOf(point("a", 1L), point("b", 2L, "other"), point("c", 3L))
        assertEquals(emptyList<ExitPointEntity>(), ExitPointHistory.prune(points))
    }
}
