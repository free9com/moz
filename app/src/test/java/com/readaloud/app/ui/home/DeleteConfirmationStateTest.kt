package com.readaloud.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeleteConfirmationStateTest {

    @Test
    fun `request stores pending book id`() {
        val state = DeleteConfirmationState().request("book-1")
        assertEquals("book-1", state.pendingBookId)
    }

    @Test
    fun `cancel clears pending book id`() {
        val state = DeleteConfirmationState().request("book-1").cancel()
        assertNull(state.pendingBookId)
    }

    @Test
    fun `consume returns pending id once and clears it`() {
        val initial = DeleteConfirmationState().request("book-1")
        val (cleared, bookId) = initial.consume()

        assertEquals("book-1", bookId)
        assertNull(cleared.pendingBookId)
        val (stillCleared, second) = cleared.consume()
        assertNull(second)
        assertNull(stillCleared.pendingBookId)
    }
}
