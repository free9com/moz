package com.readaloud.app.data.repo

import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.PositionEntity
import kotlinx.coroutines.flow.Flow

/**
 * 可选的服务端 Position 同步。默认 Noop（离线优先，本地永远可用）。
 * 接入服务端时实现该接口即可：本地先行、远端 best-effort。
 */
interface PositionSync {
    suspend fun push(position: PositionEntity)
    suspend fun pull(readerId: String, bookId: String): PositionEntity?

    object Noop : PositionSync {
        override suspend fun push(position: PositionEntity) = Unit
        override suspend fun pull(readerId: String, bookId: String): PositionEntity? = null
    }
}

class PositionRepository(
    db: AppDatabase,
    private val remote: PositionSync = PositionSync.Noop,
) {

    private val dao = db.positionDao()

    fun observe(readerId: String, bookId: String): Flow<PositionEntity?> =
        dao.observe(readerId, bookId)

    fun observeAll(readerId: String): Flow<List<PositionEntity>> = dao.observeAll(readerId)

    suspend fun get(readerId: String, bookId: String): PositionEntity? = dao.get(readerId, bookId)

    /** 本地优先双写：先落本地，再尽力同步远端；远端失败不影响本地。 */
    suspend fun save(readerId: String, bookId: String, chapterSeq: Int, paragraphSeq: Int) {
        val position = PositionEntity(
            readerId = readerId,
            bookId = bookId,
            chapterSeq = chapterSeq,
            paragraphSeq = paragraphSeq,
            updatedAt = System.currentTimeMillis(),
        )
        dao.upsert(position)
        runCatching { remote.push(position) }
    }

    suspend fun restoreFromRemote(readerId: String, bookId: String): PositionEntity? {
        val local = dao.get(readerId, bookId)
        if (local != null) return local
        val remotePosition = runCatching { remote.pull(readerId, bookId) }.getOrNull() ?: return null
        dao.upsert(remotePosition)
        return remotePosition
    }
}
