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
import com.readaloud.app.tts.TtsEngine
import com.readaloud.app.tts.TtsEngineFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val ttsEngine: TtsEngine = TtsEngineFactory.create(appContext)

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
            voiceRepository.ensureDefaults()
            settingsRepository.migrateLegacyDefaultVoice()
            // 清理旧离线音色遗留的音频文件（索引迁移只删库，文件仍需 sweep）。
            withContext(Dispatchers.IO) {
                audioDir.listFiles { file ->
                    listOf(
                        "_preset-default.wav",
                        "_preset-kokoro-female.wav",
                        "_preset-melo-female.wav",
                        "_preset-chaowen.wav",
                        "_preset-chaowen-medium.wav",
                        "_preset-kokoro-f1.wav",
                        "_preset-kokoro-f2.wav",
                        "_preset-kokoro-f3.wav",
                        "_preset-kokoro-m1.wav",
                        "_preset-kokoro-m2.wav",
                        "_preset-kokoro-xiaobei.wav",
                        "_preset-kokoro-yunxi.wav",
                    ).any { file.name.endsWith(it) }
                }?.forEach { runCatching { it.delete() } }
            }
        }
    }
}
