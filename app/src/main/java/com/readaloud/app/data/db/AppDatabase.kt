package com.readaloud.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        ParagraphEntity::class,
        PronunciationEntity::class,
        PositionEntity::class,
        BookmarkEntity::class,
        ExitPointEntity::class,
        ChapterProgressEntity::class,
        VoiceEntity::class,
        AudioCacheEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun paragraphDao(): ParagraphDao
    abstract fun pronunciationDao(): PronunciationDao
    abstract fun positionDao(): PositionDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun exitPointDao(): ExitPointDao
    abstract fun chapterProgressDao(): ChapterProgressDao
    abstract fun voiceDao(): VoiceDao
    abstract fun audioCacheDao(): AudioCacheDao

    companion object {
        private const val NAME = "readaloud.db"

        /** v1 已有数据原样保留，只新增书签/退出点/章节进度三张表。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bookmarks` (
                        `id` TEXT NOT NULL,
                        `readerId` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `chapterSeq` INTEGER NOT NULL,
                        `paragraphSeq` INTEGER NOT NULL,
                        `excerpt` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exit_points` (
                        `id` TEXT NOT NULL,
                        `readerId` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `chapterSeq` INTEGER NOT NULL,
                        `paragraphSeq` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chapter_progress` (
                        `readerId` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `chapterSeq` INTEGER NOT NULL,
                        `paragraphSeq` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`readerId`, `bookId`, `chapterSeq`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v3 给 voices 增加模型与说话人；旧默认音色映射到 Kokoro 男声。 */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `voices` ADD COLUMN `modelId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `voices` ADD COLUMN `speakerId` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `voices` SET `name` = 'Kokoro 男声', " +
                        "`modelId` = 'kokoro-int8-multi-lang-v1_1', `speakerId` = 58 " +
                        "WHERE `id` = 'preset-default'"
                )
                // voiceId 沿用 preset-default，旧缓存必须失效，否则会播回原模型音频。
                db.execSQL("DELETE FROM `audio_cache` WHERE `voiceId` = 'preset-default'")
            }
        }

        /** v4 移除 Kokoro 男声（旧 preset-default），并清理对应音频缓存。 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM `voices` WHERE `id` = 'preset-default'")
                db.execSQL("DELETE FROM `audio_cache` WHERE `voiceId` = 'preset-default'")
            }
        }

        /** v5 移除 Kokoro 女声（preset-kokoro-female），并清理对应音频缓存。 */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM `voices` WHERE `id` = 'preset-kokoro-female'")
                db.execSQL("DELETE FROM `audio_cache` WHERE `voiceId` = 'preset-kokoro-female'")
            }
        }

        /** v6 清除所有离线音色及其音频缓存，只保留系统「原女声」。 */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM `audio_cache` WHERE `voiceId` != 'preset-system-female'")
                db.execSQL("DELETE FROM `voices` WHERE `id` != 'preset-system-female'")
                db.execSQL(
                    "INSERT OR IGNORE INTO `voices` " +
                        "(`id`, `name`, `mode`, `referencePath`, `referenceText`, `preset`, `modelId`, `speakerId`) " +
                        "VALUES ('preset-system-female', '原女声', 'fixed_speaker', " +
                        "NULL, NULL, 1, 'system-zh-CN', 0)"
                )
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                )
                .fallbackToDestructiveMigration()
                .build()
    }
}
