package com.readaloud.app.data.repo

import androidx.room.withTransaction
import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.BookEntity
import com.readaloud.app.data.db.ChapterEntity
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.ParagraphEntity
import com.readaloud.app.text.BookParseDispatcher
import com.readaloud.app.text.TextPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 书籍导入与查询。导入时一次性把章节/段落落库，段落 char 偏移为全书连续偏移，
 * 与 PC 端 `server/db.py` 同构。
 */
class LibraryRepository(private val db: AppDatabase) {

    private val bookDao = db.bookDao()
    private val chapterDao = db.chapterDao()
    private val paragraphDao = db.paragraphDao()

    val readerId: String = "local"

    fun observeBooks(): Flow<List<BookEntity>> = bookDao.observeAll()

    fun observeChapters(bookId: String): Flow<List<ChapterMeta>> =
        chapterDao.observeForBook(bookId)

    fun observeAllChapters(): Flow<List<ChapterMeta>> = chapterDao.observeAll()

    fun observeParagraphs(chapterId: String): Flow<List<ParagraphEntity>> =
        paragraphDao.observeForChapter(chapterId)

    suspend fun book(bookId: String): BookEntity? = bookDao.get(bookId)

    suspend fun chapters(bookId: String): List<ChapterMeta> = chapterDao.forBook(bookId)

    suspend fun chapter(bookId: String, seq: Int): ChapterMeta? =
        chapterDao.getBySeq(bookId, seq)

    suspend fun chapterById(chapterId: String): ChapterMeta? = chapterDao.get(chapterId)

    suspend fun paragraphs(chapterId: String): List<ParagraphEntity> =
        paragraphDao.forChapter(chapterId)

    suspend fun paragraph(paragraphId: String): ParagraphEntity? = paragraphDao.get(paragraphId)

    suspend fun importBook(
        fileName: String,
        bytes: ByteArray,
        sourcePath: String? = null,
    ): String = withContext(Dispatchers.Default) {
        require(bytes.isNotEmpty()) { "文件为空" }
        val parsed = BookParseDispatcher.parse(fileName, bytes)
        require(parsed.chapters.isNotEmpty()) { "未能从文件中解析出任何章节" }

        val bookId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        db.withTransaction {
            bookDao.insert(
                BookEntity(
                    id = bookId,
                    readerId = readerId,
                    title = parsed.title,
                    author = parsed.author,
                    format = parsed.format,
                    sourcePath = sourcePath,
                    totalChars = parsed.totalChars,
                    createdAt = now,
                )
            )

            for (parsedChapter in parsed.chapters) {
                val chapterId = UUID.randomUUID().toString()
                chapterDao.insert(
                    ChapterEntity(
                        id = chapterId,
                        bookId = bookId,
                        seq = parsedChapter.seq,
                        title = parsedChapter.title,
                        charStart = parsedChapter.charStart,
                        charEnd = parsedChapter.charEnd,
                        text = "",
                    )
                )

                val batch = ArrayList<ParagraphEntity>(500)
                TextPipeline.splitParagraphs(parsedChapter.text, parsedChapter.charStart)
                    .forEachIndexed { index, paragraph ->
                        batch.add(
                            ParagraphEntity(
                                id = "$chapterId-p$index",
                                chapterId = chapterId,
                                seq = index,
                                charStart = paragraph.charStart,
                                charEnd = paragraph.charEnd,
                                text = paragraph.text,
                            )
                        )
                        if (batch.size == 500) {
                            paragraphDao.insertAll(batch)
                            batch.clear()
                        }
                    }
                if (batch.isNotEmpty()) paragraphDao.insertAll(batch)
            }
        }

        bookId
    }

    suspend fun deleteBook(bookId: String) = bookDao.delete(bookId)
}
