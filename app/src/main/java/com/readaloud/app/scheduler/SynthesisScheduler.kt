package com.readaloud.app.scheduler

import com.readaloud.app.data.db.AudioCacheEntity
import com.readaloud.app.data.db.VoiceEntity
import com.readaloud.app.data.model.VoiceMode
import com.readaloud.app.data.repo.AudioCacheRepository
import com.readaloud.app.data.repo.LibraryRepository
import com.readaloud.app.data.repo.PronunciationRepository
import com.readaloud.app.data.repo.VoiceRepository
import com.readaloud.app.settings.SettingsRepository
import com.readaloud.app.text.TextPipeline
import com.readaloud.app.tts.TtsAudio
import com.readaloud.app.tts.TtsEngine
import com.readaloud.app.tts.TtsVoiceRef
import com.readaloud.app.tts.WavUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SynthTask(
    val bookId: String,
    val chapterId: String,
    val voiceId: String,
    val paragraphId: String,
    val paragraphSeq: Int,
)

sealed interface SynthEvent {
    data class Started(val task: SynthTask) : SynthEvent
    data class Ready(val task: SynthTask, val durationSec: Double) : SynthEvent
    data class Failed(val task: SynthTask, val message: String) : SynthEvent
}

/**
 * 合成调度（D6 / D7）：
 * - 单线程串行（一个 worker 协程顺序消费队列），不与播放抢 CPU；
 * - 按调用顺序处理，「当前段优先、随后预取」由调用方入队顺序保证；
 * - 段落级落盘 + 写 audio_cache，时长用实测 PCM 帧数；
 * - 每次合成后按磁盘上限淘汰最久未访问、且不在受保护章节内的缓存。
 */
class SynthesisScheduler(
    private val scope: CoroutineScope,
    private val engine: TtsEngine,
    private val library: LibraryRepository,
    private val cache: AudioCacheRepository,
    private val pronunciations: PronunciationRepository,
    private val voices: VoiceRepository,
    private val settings: SettingsRepository,
    private val audioDir: File,
) {

    private val channel = Channel<SynthTask>(Channel.UNLIMITED)
    private val _events = MutableSharedFlow<SynthEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<SynthEvent> = _events.asSharedFlow()

    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var protectedChapters: Set<String> = emptySet()

    init {
        audioDir.mkdirs()
        scope.launch(Dispatchers.Default) { workerLoop() }
    }

    fun setProtectedChapters(chapterIds: Set<String>) {
        protectedChapters = chapterIds
    }

    /** 入队；返回 false 表示同任务已在队列/处理中。 */
    fun request(task: SynthTask): Boolean {
        val key = key(task)
        if (!inFlight.add(key)) return false
        val sent = channel.trySend(task).isSuccess
        if (!sent) inFlight.remove(key)
        return sent
    }

    fun requestMany(tasks: List<SynthTask>) {
        tasks.forEach { request(it) }
    }

    private fun key(task: SynthTask): String =
        "${task.chapterId}|${task.paragraphId}|${task.voiceId}"

    private suspend fun workerLoop() {
        for (task in channel) {
            val k = key(task)
            try {
                val cached = cache.get(task.paragraphId, task.voiceId)
                if (cached != null) {
                    if (File(cached.path).isFile) continue
                    // 索引在、文件丢：先清掉脏索引，否则这一段会永远卡在 BUFFERING。
                    cache.consume(task.paragraphId, task.voiceId)?.let { stale ->
                        runCatching { File(stale).delete() }
                    }
                }
                _events.emit(SynthEvent.Started(task))
                val entity = synthesizeParagraph(task)
                if (entity != null) {
                    _events.emit(SynthEvent.Ready(task, entity.durationSec))
                }
            } catch (e: Exception) {
                _events.emit(SynthEvent.Failed(task, e.message ?: e.javaClass.simpleName))
            } finally {
                inFlight.remove(k)
                runCatching { enforceCacheLimit() }
            }
        }
    }

    private suspend fun synthesizeParagraph(task: SynthTask): AudioCacheEntity? {
        val paragraph = library.paragraph(task.paragraphId) ?: return null
        val voice = voices.get(task.voiceId)
        val voiceRef = voice?.toRef()
        val dictionary = pronunciations.dictionary(task.bookId)

        val pieces = TextPipeline.splitForSynthesis(
            TextPipeline.applyPronunciations(paragraph.text, dictionary)
        )
        if (pieces.isEmpty()) return null

        val buffer = ByteArrayOutputStream()
        var sampleRate = engine.sampleRate
        for (piece in pieces) {
            val audio = engine.synthesize(piece, voiceRef)
            sampleRate = audio.sampleRate
            buffer.write(audio.pcm16)
        }

        val pcm = buffer.toByteArray()
        val frames = pcm.size / 2
        val duration = if (sampleRate > 0) frames.toDouble() / sampleRate else 0.0
        val audio = TtsAudio(pcm16 = pcm, sampleRate = sampleRate)
        val file = File(audioDir, "${task.chapterId}_${paragraph.seq}_${task.voiceId}.wav")
        WavUtil.writeWav(file, audio)

        val now = System.currentTimeMillis()
        val entity = AudioCacheEntity(
            id = UUID.randomUUID().toString(),
            bookId = task.bookId,
            chapterId = task.chapterId,
            paragraphId = task.paragraphId,
            voiceId = task.voiceId,
            path = file.absolutePath,
            durationSec = duration,
            sampleRate = sampleRate,
            engine = engine.engineId,
            modelId = engine.modelId,
            sizeBytes = file.length(),
            createdAt = now,
            lastAccessedAt = now,
        )
        cache.put(entity)
        return entity
    }

    private suspend fun enforceCacheLimit() {
        val limitBytes = settings.current().cacheLimitMb * 1024L * 1024L
        val evicted = cache.enforceLimit(limitBytes, protectedChapters)
        for (entity in evicted) {
            runCatching { File(entity.path).delete() }
        }
    }

    private fun VoiceEntity.toRef(): TtsVoiceRef = TtsVoiceRef(
        mode = VoiceMode.from(mode),
        referenceAudioPath = referencePath,
        referenceText = referenceText,
        modelId = modelId,
        speakerId = speakerId,
    )
}
