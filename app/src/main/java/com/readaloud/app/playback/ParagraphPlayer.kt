package com.readaloud.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.ParagraphEntity
import com.readaloud.app.data.repo.AudioCacheRepository
import com.readaloud.app.data.repo.ChapterProgressRepository
import com.readaloud.app.data.repo.LibraryRepository
import com.readaloud.app.data.repo.PositionRepository
import com.readaloud.app.scheduler.SynthEvent
import com.readaloud.app.scheduler.SynthTask
import com.readaloud.app.scheduler.SynthesisScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** 段内字符偏移换算成音频比例；整段 TTS 无句级时间戳，按字符位置近似定位。 */
internal fun paragraphSeekFraction(charOffset: Int, textLength: Int): Float {
    if (charOffset <= 0 || textLength <= 0) return 0f
    return (charOffset.toFloat() / textLength).coerceIn(0f, 0.99f)
}

/**
 * 段落级播放器（D1 / D5 / D7）。
 *
 * - 音频按段落落盘，播放当前段 = 播它自己的文件，跳转 = 从该段文件第一帧开始（天然精确）；
 * - 倍速用 ExoPlayer [PlaybackParameters]（Sonic 保音高），废弃服务端 atempo 变体；
 * - 当前段播完而下一段未就绪 → 进入 BUFFERING，不跳段、不中断；
 * - 每次切换段落把 Position 双写（本地 + 可选远端）。
 */
class ParagraphPlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val cache: AudioCacheRepository,
    private val scheduler: SynthesisScheduler,
    private val positions: PositionRepository,
    private val chapterProgress: ChapterProgressRepository,
    private val readerId: String,
    initialSpeed: Float = 1.0f,
) {

    private val player: ExoPlayer = ExoPlayer.Builder(context).build()

    private val _state = MutableStateFlow(PlaybackUiState(speed = initialSpeed))
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var paragraphs: List<ParagraphEntity> = emptyList()
    private var chapters: List<ChapterMeta> = emptyList()
    private var bookId: String? = null
    private var chapterId: String? = null
    private var chapterSeq: Int = -1
    private var voiceId: String? = null
    private var pendingParagraphId: String? = null
    private var pendingVoiceId: String? = null
    /** 从选中处起播时，记录目标段落 id 与音频 seek 比例；只作用于该段首次播放。 */
    private var pendingSeek: Pair<String, Float>? = null
    private var prefetchAhead: Int = 3
    private var advancing = false

    /** 当前实际加载进播放器的音频，切走后立即焚毁。 */
    private var activeParagraphId: String? = null
    private var activeVoice: String? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                advanceToNext()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) updateStatus(PlaybackStatus.PLAYING)
        }
    }

    /**
     * 蓝牙耳机关机/断开后音频将切回手机扬声器，系统发出此广播。
     * 正在朗读时自动暂停，避免从扬声器外放；暂停态或其他状态不受影响。
     */
    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (_state.value.status != PlaybackStatus.PLAYING) return
            player.pause()
            updateStatus(PlaybackStatus.PAUSED)
        }
    }

    init {
        player.addListener(listener)
        player.setPlaybackParameters(PlaybackParameters(initialSpeed))
        scope.launch { scheduler.events.collect { onSynthEvent(it) } }
        val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(becomingNoisyReceiver, noisyFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(becomingNoisyReceiver, noisyFilter)
        }
    }

    fun start(
        bookId: String,
        chapter: ChapterMeta,
        voiceId: String,
        startSeq: Int,
        prefetchAhead: Int = 3,
        startCharOffset: Int = 0,
    ) {
        scope.launch {
            this@ParagraphPlayer.bookId = bookId
            this@ParagraphPlayer.voiceId = voiceId
            this@ParagraphPlayer.prefetchAhead = prefetchAhead
            this@ParagraphPlayer.chapters = library.chapters(bookId)

            var target = chapter
            var loaded = library.paragraphs(target.id)
            if (loaded.isEmpty()) {
                // 目录里有连续标题产生的空章：就近跳到有正文的章节，避免一进入就报错。
                val readable = findReadableChapter(target, forward = true)
                    ?: findReadableChapter(target, forward = false)
                if (readable != null) {
                    target = readable
                    loaded = library.paragraphs(readable.id)
                }
            }
            this@ParagraphPlayer.chapterId = target.id
            this@ParagraphPlayer.chapterSeq = target.seq
            this@ParagraphPlayer.paragraphs = loaded
            updateProtectedChapters()

            _state.value = _state.value.copy(
                bookId = bookId,
                chapterId = target.id,
                chapterSeq = target.seq,
                atEnd = false,
                error = null,
            )
            if (paragraphs.isEmpty()) {
                _state.value = _state.value.copy(
                    status = PlaybackStatus.ERROR,
                    error = "这本书没有可朗读段落",
                )
                return@launch
            }
            val targetSeq = startSeq.coerceIn(0, paragraphs.lastIndex)
            val fraction = paragraphSeekFraction(startCharOffset, paragraphs[targetSeq].text.length)
            pendingSeek = paragraphs[targetSeq].id to fraction
            playSeq(targetSeq)
        }
    }

    fun togglePlayPause() {
        when (_state.value.status) {
            PlaybackStatus.PLAYING -> {
                player.pause()
                updateStatus(PlaybackStatus.PAUSED)
            }
            PlaybackStatus.PAUSED -> {
                if (player.playbackState != Player.STATE_ENDED && player.mediaItemCount > 0) {
                    player.play()
                } else {
                    val seq = _state.value.currentParagraphSeq.coerceAtLeast(0)
                    scope.launch { playSeq(seq) }
                }
            }
            PlaybackStatus.IDLE, PlaybackStatus.BUFFERING, PlaybackStatus.ERROR -> {
                val seq = _state.value.currentParagraphSeq.coerceAtLeast(0)
                scope.launch { playSeq(seq) }
            }
            PlaybackStatus.PREPARING -> Unit
        }
    }

    fun jumpToParagraph(seq: Int) {
        if (seq !in paragraphs.indices) return
        scope.launch { playSeq(seq) }
    }

    fun next() {
        val step = PlaybackContinuity.next(
            chapters = chapters,
            currentChapterSeq = chapterSeq,
            currentParagraphSeq = _state.value.currentParagraphSeq,
            currentParagraphCount = paragraphs.size,
        )
        if (step.atBookEnd) return
        scope.launch { moveTo(step) }
    }

    fun previous() {
        val step = PlaybackContinuity.previous(
            chapters = chapters,
            currentChapterSeq = chapterSeq,
            currentParagraphSeq = _state.value.currentParagraphSeq,
        )
        if (step.atBookStart) return
        scope.launch { moveTo(step) }
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 3.0f)
        player.setPlaybackParameters(PlaybackParameters(clamped))
        _state.value = _state.value.copy(speed = clamped)
    }

    /** 切换音色后从当前段落重新合成并播放，缓存仍按 voiceId 隔离。 */
    fun setVoice(voiceId: String) {
        if (this.voiceId == voiceId) return
        this.voiceId = voiceId
        val seq = _state.value.currentParagraphSeq.coerceAtLeast(0)
        scope.launch { playSeq(seq) }
    }

    private fun clearPending() {
        pendingParagraphId = null
        pendingVoiceId = null
        pendingSeek = null
    }

    fun stop() {
        player.stop()
        clearPending()
        burnActive()
        updateStatus(PlaybackStatus.IDLE)
        PlaybackService.stop(context)
    }

    fun release() {
        runCatching { context.unregisterReceiver(becomingNoisyReceiver) }
        player.removeListener(listener)
        player.release()
        burnActive()
        PlaybackService.stop(context)
    }

    /** 用完即焚：删掉当前段音频索引，并删除磁盘临时文件。 */
    private fun burnActive() {
        val active = activeParagraphId ?: return
        val voice = activeVoice ?: return
        activeParagraphId = null
        activeVoice = null
        scope.launch {
            val path = cache.consume(active, voice)
            if (path != null) runCatching { File(path).delete() }
        }
    }

    private suspend fun playSeq(seq: Int) {
        val paragraph = paragraphs.getOrNull(seq) ?: return
        val voice = voiceId ?: return

        _state.value = _state.value.copy(
            currentParagraphId = paragraph.id,
            currentParagraphSeq = seq,
            atEnd = false,
            error = null,
        )
        pendingParagraphId = paragraph.id
        pendingVoiceId = voice
        updateStatus(PlaybackStatus.PREPARING)

        savePosition(seq)

        val cached = cache.get(paragraph.id, voice)
        if (cached != null && File(cached.path).isFile) {
            cache.touch(paragraph.id, voice)
            playFile(cached.path, paragraph.id, voice)
            prefetchFrom(seq, voice)
        } else {
            updateStatus(PlaybackStatus.BUFFERING)
            enqueue(seq, voice)
            prefetchFrom(seq, voice)
        }
    }

    private fun playFile(path: String, paragraphId: String, voice: String) {
        // 切换到新段落时焚毁上一段临时文件，磁盘只保留当前 + 预取内容。
        if (activeParagraphId != paragraphId || activeVoice != voice) {
            burnActive()
        }
        activeParagraphId = paragraphId
        activeVoice = voice
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        player.prepare()
        player.setPlaybackParameters(PlaybackParameters(_state.value.speed))

        val seekFraction = pendingSeek?.takeIf { it.first == paragraphId && it.second > 0f }?.second
        if (seekFraction == null) {
            startPlayback()
            return
        }
        pendingSeek = null
        player.playWhenReady = false
        fun applySeek() {
            val duration = player.duration
            if (duration > 0) player.seekTo((duration * seekFraction).toLong())
            startPlayback()
        }
        val seekListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    player.removeListener(this)
                    applySeek()
                }
            }
        }
        player.addListener(seekListener)
        // 缓存音频可能已就绪，此时不会再来 READY 回调，必须立即定位。
        if (player.playbackState == Player.STATE_READY) {
            player.removeListener(seekListener)
            applySeek()
        }
    }

    private fun startPlayback() {
        player.playWhenReady = true
        player.play()
        updateStatus(PlaybackStatus.PLAYING)
        PlaybackService.start(context)
    }

    private fun enqueue(seq: Int, voice: String) {
        val book = bookId ?: return
        val chapter = chapterId ?: return
        val paragraph = paragraphs.getOrNull(seq) ?: return
        scheduler.request(SynthTask(book, chapter, voice, paragraph.id, paragraph.seq))
    }

    private suspend fun prefetchFrom(fromSeq: Int, voice: String) {
        val book = bookId ?: return
        val chapter = chapterId ?: return
        val tasks = PlaybackPrefetch.nextParagraphs(paragraphs, fromSeq, prefetchAhead)
            .map { SynthTask(book, chapter, voice, it.id, it.seq) }
            .toMutableList()

        val across = PlaybackContinuity.prefetchAcrossChapters(paragraphs.size, fromSeq, prefetchAhead)
        val nextChapter = chapters.filter { it.seq > chapterSeq }.minByOrNull { it.seq }
        if (across > 0 && nextChapter != null) {
            library.paragraphs(nextChapter.id).take(across).forEach {
                tasks.add(SynthTask(book, nextChapter.id, voice, it.id, it.seq))
            }
        }
        scheduler.requestMany(tasks)
    }

    /** 切到 [step] 指定的章节/段落；跨章时跳过无正文的空章。 */
    private suspend fun moveTo(step: PlaybackContinuity.Step) {
        var target = step
        var hops = 0
        while (target.chapterSeq != chapterSeq && hops++ <= chapters.size) {
            val nextChapter = chapters.firstOrNull { it.seq == target.chapterSeq } ?: return
            val loaded = library.paragraphs(nextChapter.id)
            if (loaded.isEmpty()) {
                val skipped = PlaybackContinuity.skipEmptyChapter(
                    chapters = chapters,
                    seq = nextChapter.seq,
                    forward = target.paragraphSeq >= 0,
                )
                if (skipped.atBookEnd || skipped.atBookStart) {
                    _state.value = _state.value.copy(
                        status = PlaybackStatus.PAUSED,
                        atEnd = skipped.atBookEnd,
                        error = null,
                    )
                    clearPending()
                    return
                }
                target = skipped
                continue
            }
            chapterId = nextChapter.id
            chapterSeq = nextChapter.seq
            paragraphs = loaded
            _state.value = _state.value.copy(chapterId = nextChapter.id, chapterSeq = nextChapter.seq)
            updateProtectedChapters()
            clearPending()
            break
        }
        val seq = if (target.paragraphSeq < 0) paragraphs.lastIndex else target.paragraphSeq
        playSeq(seq.coerceIn(0, paragraphs.lastIndex))
    }

    private fun advanceToNext() {
        if (advancing) return
        advancing = true
        scope.launch {
            try {
                val step = PlaybackContinuity.next(
                    chapters = chapters,
                    currentChapterSeq = chapterSeq,
                    currentParagraphSeq = _state.value.currentParagraphSeq,
                    currentParagraphCount = paragraphs.size,
                )
                if (step.atBookEnd) {
                    _state.value = _state.value.copy(atEnd = true)
                    updateStatus(PlaybackStatus.PAUSED)
                    clearPending()
                    burnActive()
                } else {
                    moveTo(step)
                }
            } finally {
                advancing = false
            }
        }
    }

    /** 从 [from] 朝一个方向找最近的有正文章节。 */
    private suspend fun findReadableChapter(
        from: ChapterMeta,
        forward: Boolean,
    ): ChapterMeta? {
        var cursor = from
        while (true) {
            val next = if (forward) {
                PlaybackContinuity.nextChapter(chapters, cursor.seq)
            } else {
                PlaybackContinuity.previousChapter(chapters, cursor.seq)
            } ?: return null
            if (library.paragraphs(next.id).isNotEmpty()) return next
            cursor = next
        }
    }

    private fun updateProtectedChapters() {
        val protected = linkedSetOf<String>()
        chapters.firstOrNull { it.seq == chapterSeq }?.let { protected.add(it.id) }
        chapters.filter { it.seq > chapterSeq }.minByOrNull { it.seq }?.let { protected.add(it.id) }
        scheduler.setProtectedChapters(protected)
    }

    private fun onSynthEvent(event: SynthEvent) {
        when (event) {
            is SynthEvent.Ready -> {
                if (event.task.bookId == bookId &&
                    event.task.paragraphId == pendingParagraphId &&
                    event.task.voiceId == pendingVoiceId
                ) {
                    scope.launch {
                        val cached = cache.get(event.task.paragraphId, event.task.voiceId)
                        if (cached != null && File(cached.path).isFile) {
                            cache.touch(event.task.paragraphId, event.task.voiceId)
                            playFile(cached.path, event.task.paragraphId, event.task.voiceId)
                            prefetchFrom(event.task.paragraphSeq, event.task.voiceId)
                        }
                    }
                }
            }
            is SynthEvent.Failed -> {
                if (event.task.paragraphId == pendingParagraphId &&
                    event.task.voiceId == pendingVoiceId
                ) {
                    _state.value = _state.value.copy(
                        status = PlaybackStatus.ERROR,
                        error = event.message,
                    )
                }
            }
            is SynthEvent.Started -> Unit
        }
    }

    private suspend fun savePosition(seq: Int) {
        val book = bookId ?: return
        if (chapterSeq < 0) return
        positions.save(readerId, book, chapterSeq, seq)
        chapterProgress.save(readerId, book, chapterSeq, seq)
    }

    private fun updateStatus(status: PlaybackStatus) {
        _state.value = _state.value.copy(status = status)
    }
}
