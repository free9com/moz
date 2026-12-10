package com.readaloud.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun get(id: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ChapterDao {
    @Query("SELECT id, bookId, seq, title, charStart, charEnd FROM chapters WHERE bookId = :bookId ORDER BY seq")
    fun observeForBook(bookId: String): Flow<List<ChapterMeta>>

    @Query("SELECT id, bookId, seq, title, charStart, charEnd FROM chapters WHERE bookId = :bookId ORDER BY seq")
    suspend fun forBook(bookId: String): List<ChapterMeta>

    @Query("SELECT id, bookId, seq, title, charStart, charEnd FROM chapters ORDER BY bookId, seq")
    fun observeAll(): Flow<List<ChapterMeta>>

    @Query("SELECT id, bookId, seq, title, charStart, charEnd FROM chapters WHERE bookId = :bookId AND seq = :seq")
    suspend fun getBySeq(bookId: String, seq: Int): ChapterMeta?

    @Query("SELECT id, bookId, seq, title, charStart, charEnd FROM chapters WHERE id = :id")
    suspend fun get(id: String): ChapterMeta?

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId")
    suspend fun countForBook(bookId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(chapter: ChapterEntity)
}

@Dao
interface ParagraphDao {
    @Query("SELECT * FROM paragraphs WHERE chapterId = :chapterId ORDER BY seq")
    fun observeForChapter(chapterId: String): Flow<List<ParagraphEntity>>

    @Query("SELECT * FROM paragraphs WHERE chapterId = :chapterId ORDER BY seq")
    suspend fun forChapter(chapterId: String): List<ParagraphEntity>

    @Query("SELECT * FROM paragraphs WHERE id = :id")
    suspend fun get(id: String): ParagraphEntity?

    @Query("SELECT * FROM paragraphs WHERE chapterId = :chapterId AND seq = :seq")
    suspend fun getBySeq(chapterId: String, seq: Int): ParagraphEntity?

    @Query("SELECT COUNT(*) FROM paragraphs WHERE chapterId = :chapterId")
    suspend fun countForChapter(chapterId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(paragraphs: List<ParagraphEntity>)
}

@Dao
interface PronunciationDao {
    @Query("SELECT * FROM pronunciations WHERE bookId = :bookId ORDER BY surface")
    fun observeForBook(bookId: String): Flow<List<PronunciationEntity>>

    @Query("SELECT * FROM pronunciations WHERE bookId = :bookId ORDER BY surface")
    suspend fun forBook(bookId: String): List<PronunciationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: PronunciationEntity)

    @Query("DELETE FROM pronunciations WHERE bookId = :bookId AND surface = :surface")
    suspend fun delete(bookId: String, surface: String)
}

@Dao
interface PositionDao {
    @Query("SELECT * FROM positions WHERE readerId = :readerId")
    fun observeAll(readerId: String): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions WHERE readerId = :readerId AND bookId = :bookId")
    suspend fun get(readerId: String, bookId: String): PositionEntity?

    @Query("SELECT * FROM positions WHERE readerId = :readerId AND bookId = :bookId")
    fun observe(readerId: String, bookId: String): Flow<PositionEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(position: PositionEntity)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE readerId = :readerId AND bookId = :bookId ORDER BY createdAt DESC")
    fun observeForBook(readerId: String, bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE readerId = :readerId ORDER BY createdAt DESC")
    fun observeAll(readerId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE readerId = :readerId AND bookId = :bookId AND chapterSeq = :chapterSeq AND paragraphSeq = :paragraphSeq LIMIT 1")
    suspend fun find(readerId: String, bookId: String, chapterSeq: Int, paragraphSeq: Int): BookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ExitPointDao {
    @Query("SELECT * FROM exit_points WHERE readerId = :readerId AND bookId = :bookId ORDER BY updatedAt DESC LIMIT 3")
    fun observeForBook(readerId: String, bookId: String): Flow<List<ExitPointEntity>>

    @Query("SELECT * FROM exit_points WHERE readerId = :readerId ORDER BY updatedAt DESC")
    suspend fun all(readerId: String): List<ExitPointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: ExitPointEntity)

    @Query("DELETE FROM exit_points WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ChapterProgressDao {
    @Query("SELECT * FROM chapter_progress WHERE readerId = :readerId AND bookId = :bookId AND chapterSeq = :chapterSeq")
    fun observe(readerId: String, bookId: String, chapterSeq: Int): Flow<ChapterProgressEntity?>

    @Query("SELECT * FROM chapter_progress WHERE readerId = :readerId AND bookId = :bookId AND chapterSeq = :chapterSeq")
    suspend fun get(readerId: String, bookId: String, chapterSeq: Int): ChapterProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ChapterProgressEntity)
}

@Dao
interface VoiceDao {
    @Query("SELECT * FROM voices ORDER BY preset DESC, name")
    fun observeAll(): Flow<List<VoiceEntity>>

    @Query("SELECT * FROM voices ORDER BY preset DESC, name")
    suspend fun getAll(): List<VoiceEntity>

    @Query("SELECT * FROM voices WHERE id = :id")
    suspend fun get(id: String): VoiceEntity?

    @Query("SELECT COUNT(*) FROM voices")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(voice: VoiceEntity)

    @Query("DELETE FROM voices WHERE id = :id AND preset = 0")
    suspend fun delete(id: String)
}

@Dao
interface AudioCacheDao {
    @Query("SELECT * FROM audio_cache WHERE chapterId = :chapterId AND voiceId = :voiceId ORDER BY paragraphId")
    suspend fun forChapter(chapterId: String, voiceId: String): List<AudioCacheEntity>

    @Query("SELECT * FROM audio_cache WHERE paragraphId = :paragraphId AND voiceId = :voiceId")
    suspend fun get(paragraphId: String, voiceId: String): AudioCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AudioCacheEntity)

    @Query("DELETE FROM audio_cache WHERE paragraphId = :paragraphId AND voiceId = :voiceId")
    suspend fun delete(paragraphId: String, voiceId: String)

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM audio_cache")
    suspend fun totalBytes(): Long

    @Query("SELECT * FROM audio_cache ORDER BY lastAccessedAt ASC")
    suspend fun allByLeastRecent(): List<AudioCacheEntity>

    @Query("UPDATE audio_cache SET lastAccessedAt = :timestamp WHERE paragraphId = :paragraphId AND voiceId = :voiceId")
    suspend fun touch(paragraphId: String, voiceId: String, timestamp: Long)

    @Query("DELETE FROM audio_cache WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM audio_cache WHERE chapterId = :chapterId")
    suspend fun deleteForChapter(chapterId: String)
}
