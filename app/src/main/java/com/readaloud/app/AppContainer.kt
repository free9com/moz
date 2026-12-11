package com.readaloud.app

import android.content.Context
import com.readaloud.app.data.db.AppDatabase
import com.readaloud.app.data.repo.AudioCacheRepository
import com.readaloud.app.data.repo.BookmarkRepository
import com.readaloud.app.data.repo.ChapterProgressRepository
import com.readaloud.app.data.repo.ExitPointRepository
import com.readaloud.app.data.repo.LibraryRepository
import com.readaloud.app.data.repo.PositionRepository
import com.readaloud.app.data.repo.PositionSync
import com.readaloud.app.data.repo.PronunciationRepository
import com.readaloud.app.data.repo.VoiceRepository
import com.readaloud.app.playback.ParagraphPlayer
import com.readaloud.app.scheduler.SynthesisScheduler
import com.readaloud.app.settings.SettingsRepository
import com.readaloud.app.tts.ModelManager
import com.readaloud.app.tts.TtsEngine
import com.readaloud.app.tts.TtsEngineFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * 手写依赖装配（不引入 DI 框架）。
 *
 * 关键：数据库、播放器、调度器都是 **app 级单例** —— 播放器不放在 ViewModel 里，
 * 这样切后台/旋转/返回首页都不会中断朗读（P4：息屏/后台优雅恢复）。
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val applicationScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: AppDatabase = AppDatabase.build(appContext)

    val libraryRepository = LibraryRepository(database)
    val pronunciationRepository = PronunciationRepository(database)
    val positionRepository = PositionRepository(database, PositionSync.Noop)
    val bookmarkRepository = BookmarkRepository(database)
    val exitPointRepository = ExitPointRepository(database)
    val chapterProgressRepository = ChapterProgressRepository(database)
    val voiceRepository = VoiceRepository(database)
    val audioCacheRepository = AudioCacheRepository(database)
    val settingsRepository = SettingsRepository(appContext)
    val modelManager = ModelManager(appContext)

    val ttsEngine: TtsEngine = TtsEngineFactory.create(appContext, modelManager.modelsDir)

    val audioDir: File = File(appContext.filesDir, "audio")

    val scheduler = SynthesisScheduler(
        scope = applicationScope,
        engine = ttsEngine,
        library = libraryRepository,
        cache = audioCacheRepository,
        pronunciations = pronunciationRepository,
        voices = voiceRepository,
        settings = settingsRepository,
        audioDir = audioDir,
    )

    val player = ParagraphPlayer(
        context = appContext,
        scope = applicationScope,
        library = libraryRepository,
        cache = audioCacheRepository,
        scheduler = scheduler,
        positions = positionRepository,
        chapterProgress = chapterProgressRepository,
        readerId = libraryRepository.readerId,
    )

    val readerId: String get() = libraryRepository.readerId

    fun bootstrap() {
        applicationScope.launch {
            // 内嵌离线包：首次启动把 assets 中的模型归档解压到私有目录（耗时 IO）。
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                modelManager.installBundledModels()
            }
            voiceRepository.ensureDefaults()
            // 清理已移除音色遗留的音频文件（迁移只删了索引，文件仍需 sweep）。
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                audioDir.listFiles { file ->
                    file.name.endsWith("_preset-default.wav") ||
                        file.name.endsWith("_preset-kokoro-female.wav")
                }?.forEach { runCatching { it.delete() } }
            }
        }
    }
}
