package com.readaloud.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room schema 与 PC 端 `server/db.py` 同构。
 *
 * 与 PC 端的差异（见 03-target-architecture.md D1/D2）：
 * - 新增 `audio_cache`（段落级音频文件索引），替代整章的 `audio_files`；
 * - `voices` 增加 `mode` / `referenceText`（reference_clone 模式需要参考文本）；
 * - 省略 `jobs` 表：端侧用内存队列（D6/D7），不落库。
 */

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val readerId: String,
    val title: String,
    val author: String?,
    val format: String,
    val sourcePath: String?,
    val totalChars: Int,
    val createdAt: Long,
)

@Entity(
    tableName = "chapters",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index("bookId"),
        Index(value = ["bookId", "seq"], unique = true),
    ],
)
data class ChapterEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val seq: Int,
    val title: String?,
    val charStart: Int,
    val charEnd: Int,
    val text: String,
)

/** 章节导航用的轻量投影：不读 text 列，避免大章触发 CursorWindow 限制。 */
data class ChapterMeta(
    val id: String,
    val bookId: String,
    val seq: Int,
    val title: String?,
    val charStart: Int,
    val charEnd: Int,
)

@Entity(
    tableName = "paragraphs",
    foreignKeys = [
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index("chapterId"),
        Index(value = ["chapterId", "seq"], unique = true),
    ],
)
data class ParagraphEntity(
    @PrimaryKey val id: String,
    val chapterId: String,
    val seq: Int,
    /** 全书连续字符偏移，与 PC 端同一口径。 */
    val charStart: Int,
    val charEnd: Int,
    val text: String,
)

@Entity(
    tableName = "pronunciations",
    primaryKeys = ["bookId", "surface"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("bookId")],
)
data class PronunciationEntity(
    val bookId: String,
    val surface: String,
    val reading: String,
)

@Entity(
    tableName = "positions",
    primaryKeys = ["readerId", "bookId"],
)
data class PositionEntity(
    val readerId: String,
    val bookId: String,
    val chapterSeq: Int,
    val paragraphSeq: Int,
    val updatedAt: Long,
)

/** 阅读位置书签：按段落收藏，可从书签列表跳回。 */
@Entity(tableName = "bookmarks", primaryKeys = ["id"])
data class BookmarkEntity(
    val id: String,
    val readerId: String,
    val bookId: String,
    val chapterSeq: Int,
    val paragraphSeq: Int,
    /** 收藏时的段落摘要，列表里无需再查正文。 */
    val excerpt: String,
    val createdAt: Long,
)

/** 退出点历史：每本书各自保留最近 3 个，退出阅读/听书时记录。 */
@Entity(tableName = "exit_points", primaryKeys = ["id"])
data class ExitPointEntity(
    val id: String,
    val readerId: String,
    val bookId: String,
    val chapterSeq: Int,
    val paragraphSeq: Int,
    val updatedAt: Long,
)

/** 每章独立记住最后读到的段落，目录切章后仍可续读。 */
@Entity(tableName = "chapter_progress", primaryKeys = ["readerId", "bookId", "chapterSeq"])
data class ChapterProgressEntity(
    val readerId: String,
    val bookId: String,
    val chapterSeq: Int,
    val paragraphSeq: Int,
    val updatedAt: Long,
)

@Entity(tableName = "voices")
data class VoiceEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** fixed_speaker | reference_clone */
    val mode: String,
    /** reference_clone 模式的参考音频路径（app 私有目录） */
    val referencePath: String?,
    /** reference_clone 模式的参考文本，必须与参考音频逐字一致 */
    val referenceText: String?,
    val preset: Boolean,
    /** ModelCatalog 中的模型目录名；空值表示旧版默认模型。 */
    val modelId: String = "",
    /** fixed_speaker 模型的说话人编号；单说话人模型用 0。 */
    val speakerId: Int = 0,
)

@Entity(
    tableName = "audio_cache",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ChapterEntity::class,
            parentColumns = ["id"],
            childColumns = ["chapterId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["paragraphId", "voiceId"], unique = true),
        Index("chapterId"),
        Index("lastAccessedAt"),
    ],
)
data class AudioCacheEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val chapterId: String,
    val paragraphId: String,
    val voiceId: String,
    /** app 私有目录下的段落级 WAV 绝对路径 */
    val path: String,
    /** 实测时长（秒），= PCM 帧数 ÷ 采样率 */
    val durationSec: Double,
    val sampleRate: Int,
    val engine: String,
    val modelId: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val lastAccessedAt: Long,
)
