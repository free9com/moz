package com.readaloud.app.data.repo

import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.BookmarkEntity
import com.readaloud.app.data.db.ChapterProgressEntity
import com.readaloud.app.data.db.ExitPointEntity
import com.readaloud.app.util.ExitPointHistory
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** 段落书签：同一段落再点一次即取消。 */
class BookmarkRepository(db: AppDatabase) {

    private val dao = db.bookmarkDao()

    fun observeForBook(readerId: String, bookId: String): Flow<List<BookmarkEntity>> =
        dao.observeForBook(readerId, bookId)

    fun observeAll(readerId: String): Flow<List<BookmarkEntity>> = dao.observeAll(readerId)

    suspend fun contains(readerId: String, bookId: String, chapterSeq: Int, paragraphSeq: Int): Boolean =
        dao.find(readerId, bookId, chapterSeq, paragraphSeq) != null

    /** @return 切换后的收藏状态：true 表示已收藏。 */
    suspend fun toggle(
        readerId: String,
        bookId: String,
        chapterSeq: Int,
        paragraphSeq: Int,
        excerpt: String,
    ): Boolean {
        val existing = dao.find(readerId, bookId, chapterSeq, paragraphSeq)
        if (existing != null) {
            dao.delete(existing.id)
            return false
        }
        dao.insert(
            BookmarkEntity(
                id = UUID.randomUUID().toString(),
                readerId = readerId,
                bookId = bookId,
                chapterSeq = chapterSeq,
                paragraphSeq = paragraphSeq,
                excerpt = excerpt.take(80),
                createdAt = System.currentTimeMillis(),
            )
        )
        return true
    }

    suspend fun remove(id: String) = dao.delete(id)
}

/** 退出点：每本书各自只留最近 3 个，旧的自动淘汰。 */
class ExitPointRepository(db: AppDatabase) {

    private val dao = db.exitPointDao()

    fun observeForBook(readerId: String, bookId: String): Flow<List<ExitPointEntity>> =
        dao.observeForBook(readerId, bookId)

    suspend fun save(readerId: String, bookId: String, chapterSeq: Int, paragraphSeq: Int) {
        dao.insert(
            ExitPointEntity(
                id = UUID.randomUUID().toString(),
                readerId = readerId,
                bookId = bookId,
                chapterSeq = chapterSeq,
                paragraphSeq = paragraphSeq,
                updatedAt = System.currentTimeMillis(),
            )
        )
        ExitPointHistory.prune(dao.all(readerId)).forEach { dao.delete(it.id) }
    }

    suspend fun remove(id: String) = dao.delete(id)
}

/** 每章的续读落点，供目录切章后回来时接着读。 */
class ChapterProgressRepository(db: AppDatabase) {

    private val dao = db.chapterProgressDao()

    fun observe(readerId: String, bookId: String, chapterSeq: Int): Flow<ChapterProgressEntity?> =
        dao.observe(readerId, bookId, chapterSeq)

    suspend fun get(readerId: String, bookId: String, chapterSeq: Int): ChapterProgressEntity? =
        dao.get(readerId, bookId, chapterSeq)

    suspend fun save(readerId: String, bookId: String, chapterSeq: Int, paragraphSeq: Int) {
        dao.upsert(
            ChapterProgressEntity(
                readerId = readerId,
                bookId = bookId,
                chapterSeq = chapterSeq,
                paragraphSeq = paragraphSeq,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }
}
