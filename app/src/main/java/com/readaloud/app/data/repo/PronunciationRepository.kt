package com.readaloud.app.data.repo

import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.PronunciationEntity
import com.readaloud.app.text.PronunciationDictionary
import kotlinx.coroutines.flow.Flow

class PronunciationRepository(db: AppDatabase) {

    private val dao = db.pronunciationDao()

    fun observe(bookId: String): Flow<List<PronunciationEntity>> = dao.observeForBook(bookId)

    /** 供合成管线使用的 surface → reading 映射，保持长词优先交给 pipeline 排序。 */
    suspend fun dictionary(bookId: String): Map<String, String> =
        PronunciationDictionary.normalize(dao.forBook(bookId).map { it.surface to it.reading })

    suspend fun upsert(bookId: String, surface: String, reading: String) {
        val key = surface.trim()
        if (key.isEmpty()) return
        dao.upsert(PronunciationEntity(bookId = bookId, surface = key, reading = reading))
    }

    suspend fun delete(bookId: String, surface: String) = dao.delete(bookId, surface)

    /** 词典可回溯：返回逐条「替换前 → 替换后」的对照。 */
    suspend fun trace(bookId: String, text: String): PronunciationDictionary.Trace =
        PronunciationDictionary.trace(text, dictionary(bookId))
}
