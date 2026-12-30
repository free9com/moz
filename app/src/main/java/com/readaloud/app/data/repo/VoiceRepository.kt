package com.readaloud.app.data.repo

import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.VoiceEntity
import com.readaloud.app.data.model.VoiceMode
import kotlinx.coroutines.flow.Flow

class VoiceRepository(db: AppDatabase) {

    private val dao = db.voiceDao()

    fun observeAll(): Flow<List<VoiceEntity>> = dao.observeAll()

    suspend fun getAll(): List<VoiceEntity> = dao.getAll()

    suspend fun get(id: String): VoiceEntity? = dao.get(id)

    suspend fun upsert(voice: VoiceEntity) = dao.insert(voice)

    suspend fun delete(id: String) = dao.delete(id)

    /** 只保留系统声音预置；旧版离线音色随之清除，避免升级后仍出现在音色列表里。 */
    suspend fun ensureDefaults(): VoiceEntity {
        dao.getAll().forEach { voice ->
            if (voice.id != DEFAULT_VOICE_ID) dao.delete(voice.id)
        }
        if (dao.get(DEFAULT_VOICE_ID) == null) dao.insert(PRESET_VOICES.first())
        return dao.get(DEFAULT_VOICE_ID) ?: dao.getAll().first()
    }

    companion object {
        const val DEFAULT_VOICE_ID = "preset-system-female"

        val PRESET_VOICES: List<VoiceEntity> = listOf(
            VoiceEntity(
                id = DEFAULT_VOICE_ID,
                name = "原女声",
                mode = VoiceMode.FIXED_SPEAKER.value,
                referencePath = null,
                referenceText = null,
                preset = true,
                modelId = "system-zh-CN",
            ),
        )
    }
}
