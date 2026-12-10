package com.readaloud.app.data.repo

import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.AudioCacheEntity
import com.readaloud.app.data.model.ManifestCodec
import com.readaloud.app.text.TextPipeline
import com.readaloud.app.text.TextPipeline.ManifestEntry

/**
 * 段落级音频缓存的索引与查询（D1：按段落落盘，不落整章文件）。
 *
 * manifest 不单独落库：第 i 段的 start = 前 i 段实测时长之和，
 * 由 [buildChapterManifest] 按段落顺序现算，严格保持三字段契约。
 */
class AudioCacheRepository(db: AppDatabase) {

    private val dao = db.audioCacheDao()
    private val paragraphDao = db.paragraphDao()

    suspend fun forChapter(chapterId: String, voiceId: String): Map<String, AudioCacheEntity> =
        dao.forChapter(chapterId, voiceId).associateBy { it.paragraphId }

    suspend fun get(paragraphId: String, voiceId: String): AudioCacheEntity? =
        dao.get(paragraphId, voiceId)

    suspend fun put(entry: AudioCacheEntity) = dao.upsert(entry)

    suspend fun touch(paragraphId: String, voiceId: String) =
        dao.touch(paragraphId, voiceId, System.currentTimeMillis())

    /** 段落播完后立即焚毁：删索引并返回文件路径，由调用方删除磁盘文件。 */
    suspend fun consume(paragraphId: String, voiceId: String): String? {
        val entry = dao.get(paragraphId, voiceId) ?: return null
        dao.delete(paragraphId, voiceId)
        return entry.path
    }

    suspend fun totalBytes(): Long = dao.totalBytes()

    suspend fun deleteForChapter(chapterId: String) = dao.deleteForChapter(chapterId)

    suspend fun buildChapterManifest(chapterId: String, voiceId: String): List<ManifestEntry> {
        val paragraphs = paragraphDao.forChapter(chapterId)
        val cache = forChapter(chapterId, voiceId)
        var elapsed = 0.0
        val manifest = ArrayList<ManifestEntry>()
        for (paragraph in paragraphs) {
            val cached = cache[paragraph.id] ?: continue
            manifest.add(
                ManifestEntry(
                    paragraphId = paragraph.id,
                    start = TextPipeline.roundTo3(elapsed),
                    duration = TextPipeline.roundTo3(cached.durationSec),
                )
            )
            elapsed += cached.durationSec
        }
        return manifest
    }

    suspend fun exportChapterManifestJson(chapterId: String, voiceId: String): String =
        ManifestCodec.encode(buildChapterManifest(chapterId, voiceId))

    /**
     * 磁盘上限淘汰：按「最久未访问且不在受保护章节范围内」淘汰，直到占用 ≤ limitBytes。
     * 返回被淘汰的记录，调用方负责删除对应磁盘文件。
     */
    suspend fun enforceLimit(
        limitBytes: Long,
        protectedChapterIds: Set<String>,
    ): List<AudioCacheEntity> {
        var total = dao.totalBytes()
        if (total <= limitBytes) return emptyList()

        val evicted = ArrayList<AudioCacheEntity>()
        for (candidate in dao.allByLeastRecent()) {
            if (total <= limitBytes) break
            if (candidate.chapterId in protectedChapterIds) continue
            evicted.add(candidate)
            total -= candidate.sizeBytes
        }
        if (evicted.isNotEmpty()) {
            dao.deleteByIds(evicted.map { it.id })
        }
        return evicted
    }
}
