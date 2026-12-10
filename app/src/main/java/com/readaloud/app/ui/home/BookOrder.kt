package com.readaloud.app.ui.home

import com.readaloud.app.data.db.BookEntity
import com.readaloud.app.data.db.PositionEntity

/** 书架按最近阅读时间倒序；没读过的书退回导入时间。 */
object BookOrder {
    fun byLastRead(books: List<BookEntity>, positions: List<PositionEntity>): List<BookEntity> {
        val byBook = positions.associateBy { it.bookId }
        return books.sortedByDescending { byBook[it.id]?.updatedAt ?: it.createdAt }
    }
}
