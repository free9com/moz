package com.readaloud.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.BookEntity
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.BookmarkEntity
import com.readaloud.app.playback.PlaybackStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BookmarkUi(
    val id: String,
    val bookId: String,
    val chapterSeq: Int,
    val paragraphSeq: Int,
    val bookTitle: String,
    val chapterTitle: String,
    val excerpt: String,
)

/** 书架顶部展示的当前朗读内容，TXT / EPUB 都由播放器真实落点驱动。 */
data class NowPlayingUi(
    val bookId: String,
    val chapterSeq: Int,
    val paragraphSeq: Int,
    val chapterTitle: String,
    val text: String,
    val playing: Boolean,
)

class HomeViewModel(private val container: AppContainer) : ViewModel() {

    private val readerId = container.readerId

    val books: StateFlow<List<BookEntity>> = combine(
        container.libraryRepository.observeBooks(),
        container.positionRepository.observeAll(readerId),
    ) { allBooks, positions -> BookOrder.byLastRead(allBooks, positions) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarks: StateFlow<List<BookmarkUi>> = combine(
        books,
        container.libraryRepository.observeAllChapters(),
        container.bookmarkRepository.observeAll(readerId),
    ) { allBooks, chapters, saved ->
        saved.mapNotNull { bookmark: BookmarkEntity ->
            val book = allBooks.firstOrNull { it.id == bookmark.bookId } ?: return@mapNotNull null
            BookmarkUi(
                id = bookmark.id,
                bookId = bookmark.bookId,
                chapterSeq = bookmark.chapterSeq,
                paragraphSeq = bookmark.paragraphSeq,
                bookTitle = book.title,
                chapterTitle = chapterTitle(chapters, bookmark.bookId, bookmark.chapterSeq),
                excerpt = bookmark.excerpt,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 亮屏时在书架显示正在朗读的段落，点击可跳回该段落。 */
    val nowPlaying: StateFlow<NowPlayingUi?> = container.player.state
        .map { state ->
            val bookId = state.bookId ?: return@map null
            val chapterId = state.chapterId ?: return@map null
            val paragraphId = state.currentParagraphId ?: return@map null
            if (state.status == PlaybackStatus.IDLE || state.status == PlaybackStatus.ERROR) {
                return@map null
            }
            val chapter = container.libraryRepository.chapterById(chapterId)
            val paragraph = container.libraryRepository.paragraph(paragraphId)
            NowPlayingUi(
                bookId = bookId,
                chapterSeq = state.chapterSeq,
                paragraphSeq = state.currentParagraphSeq.coerceAtLeast(0),
                chapterTitle = chapter?.title ?: "第 ${state.chapterSeq + 1} 章",
                text = paragraph?.text.orEmpty(),
                playing = state.status == PlaybackStatus.PLAYING,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _deleteConfirmation = MutableStateFlow(DeleteConfirmationState())
    val deleteConfirmation: StateFlow<DeleteConfirmationState> = _deleteConfirmation.asStateFlow()

    private fun chapterTitle(
        chapters: List<ChapterMeta>,
        bookId: String,
        chapterSeq: Int,
    ): String = chapters.firstOrNull { it.bookId == bookId && it.seq == chapterSeq }?.title
        ?: "第 ${chapterSeq + 1} 章"

    fun importBook(fileName: String, bytes: ByteArray) {
        viewModelScope.launch {
            _importing.value = true
            try {
                container.libraryRepository.importBook(fileName, bytes)
                _message.value = "导入成功：$fileName"
            } catch (e: Exception) {
                _message.value = "导入失败：${e.message ?: "未知错误"}"
            } finally {
                _importing.value = false
            }
        }
    }

    suspend fun resumeChapterSeq(bookId: String): Int {
        val position = container.positionRepository.get(readerId, bookId)
        return position?.chapterSeq ?: 0
    }

    /** 从书签续读：同时写全局位置和本章进度。 */
    suspend fun resumeAt(bookId: String, chapterSeq: Int, paragraphSeq: Int) {
        container.positionRepository.save(readerId, bookId, chapterSeq, paragraphSeq)
        container.chapterProgressRepository.save(readerId, bookId, chapterSeq, paragraphSeq)
    }

    fun togglePlayback() = container.player.togglePlayPause()

    fun removeBookmark(id: String) {
        viewModelScope.launch { container.bookmarkRepository.remove(id) }
    }

    fun deleteBook(bookId: String) {
        viewModelScope.launch {
            container.libraryRepository.deleteBook(bookId)
        }
    }

    fun requestDelete(bookId: String) {
        _deleteConfirmation.value = _deleteConfirmation.value.request(bookId)
    }

    fun cancelDelete() {
        _deleteConfirmation.value = _deleteConfirmation.value.cancel()
    }

    fun confirmDelete() {
        val (next, bookId) = _deleteConfirmation.value.consume()
        _deleteConfirmation.value = next
        if (bookId != null) deleteBook(bookId)
    }

    fun clearMessage() {
        _message.value = null
    }
}
