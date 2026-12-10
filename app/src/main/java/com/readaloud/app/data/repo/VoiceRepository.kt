package com.readaloud.app.data.repo

import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.db.VoiceEntity
import com.readaloud.app.data.model.VoiceMode
import com.readaloud.app.tts.ModelCatalog
import kotlinx.coroutines.flow.Flow

class VoiceRepository(db: AppDatabase) {

    private val dao = db.voiceDao()

    fun observeAll(): Flow<List<VoiceEntity>> = dao.observeAll()

    suspend fun getAll(): List<VoiceEntity> = dao.getAll()

    suspend fun get(id: String): VoiceEntity? = dao.get(id)

    suspend fun upsert(voice: VoiceEntity) = dao.insert(voice)

    suspend fun delete(id: String) = dao.delete(id)

    /** 预置固定音色；已存在的用户音色与自定义音色保持不变。 */
    suspend fun ensureDefaults(): VoiceEntity {
        PRESET_VOICES.forEach { voice ->
            if (dao.get(voice.id) == null) dao.insert(voice)
        }
        return dao.get(DEFAULT_VOICE_ID) ?: dao.getAll().first()
    }

    companion object {
        const val DEFAULT_VOICE_ID = "preset-melo-female"

        val PRESET_VOICES: List<VoiceEntity> = listOf(
            VoiceEntity(
                id = "preset-chaowen",
                name = "超文（男）",
                mode = VoiceMode.FIXED_SPEAKER.value,
                referencePath = null,
                referenceText = null,
                preset = true,
                modelId = ModelCatalog.CHAOWEN_DIR,
            ),
            VoiceEntity(
                id = "preset-melo-female",
                name = "Melo 女声",
                mode = VoiceMode.FIXED_SPEAKER.value,
                referencePath = null,
                referenceText = null,
                preset = true,
                modelId = ModelCatalog.MELO_DIR,
            ),
        )
    }
}
