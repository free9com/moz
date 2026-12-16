package com.readaloud.app.ui.listen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.ParagraphEntity
import com.readaloud.app.data.db.VoiceEntity
import com.readaloud.app.data.repo.VoiceRepository
import com.readaloud.app.playback.PlaybackStatus
import com.readaloud.app.playback.PlaybackUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ListenViewModel(
    private val container: AppContainer,
    val bookId: String,
    val chapterSeq: Int,
    private val startSeq: Int = -1,
) : ViewModel() {

    private val repo = container.libraryRepository

    val playerState: StateFlow<PlaybackUiState> = container.player.state

    private val _chapter = MutableStateFlow<ChapterMeta?>(null)
    val chapter: StateFlow<ChapterMeta?> = _chapter.asStateFlow()

    /** 段落列表跟随实际播放章节，跨章后自动换成下一章。 */
    val paragraphs: StateFlow<List<ParagraphEntity>> = playerState
        .map { it.chapterId }
        .distinctUntilChanged()
        .flatMapLatest { chapterId ->
            if (bookId == playerState.value.bookId && chapterId != null) {
                repo.observeParagraphs(chapterId)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _voices = MutableStateFlow<List<VoiceEntity>>(emptyList())
    val voices: StateFlow<List<VoiceEntity>> = _voices.asStateFlow()

    private val _currentVoiceId = MutableStateFlow(VoiceRepository.DEFAULT_VOICE_ID)
    val currentVoiceId: StateFlow<String> = _currentVoiceId.asStateFlow()

    private var resumeSeq = if (startSeq >= 0) startSeq else 0
    private var started = false

    init {
        viewModelScope.launch {
            val chapter = repo.chapter(bookId, chapterSeq) ?: return@launch
            _chapter.value = chapter
            _voices.value = container.voiceRepository.getAll()
            if (_voices.value.none { it.id == _currentVoiceId.value }) {
                _currentVoiceId.value = VoiceRepository.PRESET_VOICES.first().id
            }

            if (startSeq < 0) {
                val progress = container.chapterProgressRepository.get(container.readerId, bookId, chapterSeq)
                val position = container.positionRepository.get(container.readerId, bookId)
                resumeSeq = progress?.paragraphSeq
                    ?: position?.takeIf { it.chapterSeq == chapterSeq }?.paragraphSeq
                    ?: 0
            }
        }
        viewModelScope.launch {
            playerState
                .map { it.chapterSeq }
                .distinctUntilChanged()
                .filter { it >= 0 }
                .collect { seq ->
                    if (playerState.value.bookId == bookId) {
                        repo.chapter(bookId, seq)?.let { _chapter.value = it }
                    }
                }
        }
    }

    /** 首次进入听书页自动开读；返回该页时若仍在同一章播放则续上，不重启。 */
    fun ensureStarted() {
        if (started) return
        val chapter = _chapter.value ?: return
        started = true
        val current = container.player.state.value
        // 从指定段落开始朗读时必须重启，否则会沿用正在播放的落点。
        if (startSeq < 0 &&
            current.chapterId == chapter.id &&
            current.bookId == bookId &&
            current.status != PlaybackStatus.ERROR &&
            current.status != PlaybackStatus.IDLE
        ) return

        viewModelScope.launch {
            val voiceId = _currentVoiceId.value
            val prefetchAhead = container.settingsRepository.current().prefetchAhead.coerceAtLeast(3)
            container.player.start(bookId, chapter, voiceId, resumeSeq, prefetchAhead)
        }
    }

    /** 从指定段落开始朗读；charOffset > 0 时从该段选中处起播。 */
    fun startAt(seq: Int, charOffset: Int = 0) {
        started = true
        viewModelScope.launch {
            // seq 是阅读页当前章（构造参数 chapterSeq）的段落下标，章节必须与之匹配。
            // 不能用 _chapter.value：它跟随播放器的章节，暂停在旧章、用户翻到新章阅读后
            // 长按朗读时会拿「旧章 + 新章的段落下标」起播，表现为仍从原处朗读。
            val chapter = repo.chapter(bookId, chapterSeq) ?: _chapter.value ?: return@launch
            val voiceId = _currentVoiceId.value
            val prefetchAhead = container.settingsRepository.current().prefetchAhead.coerceAtLeast(3)
            container.player.start(
                bookId,
                chapter,
                voiceId,
                seq.coerceAtLeast(0),
                prefetchAhead,
                charOffset.coerceAtLeast(0),
            )
        }
    }

    /** 离开听书页时记录退出点，回到首页可快速续读。 */
    fun saveExitPoint() {
        val state = playerState.value
        if (state.bookId != bookId || state.chapterSeq < 0) return
        container.applicationScope.launch {
            container.exitPointRepository.save(
                container.readerId,
                bookId,
                state.chapterSeq,
                state.currentParagraphSeq.coerceAtLeast(0),
            )
        }
    }

    fun toggle() = container.player.togglePlayPause()

    fun jump(seq: Int) = container.player.jumpToParagraph(seq)

    fun next() = container.player.next()

    fun previous() = container.player.previous()

    fun setSpeed(speed: Float) = container.player.setSpeed(speed)

    /** 循环切换预置音色；切换后由播放器从当前段落重新合成。 */
    fun cycleVoice() {
        if (_voices.value.isEmpty()) return
        val index = _voices.value.indexOfFirst { it.id == _currentVoiceId.value }
        val next = _voices.value[(index + 1).mod(_voices.value.size)]
        _currentVoiceId.value = next.id
        container.player.setVoice(next.id)
    }
}
