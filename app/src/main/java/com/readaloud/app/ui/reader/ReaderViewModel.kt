package com.readaloud.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.BookmarkEntity
import com.readaloud.app.data.db.ChapterMeta
import com.readaloud.app.data.db.ChapterProgressEntity
import com.readaloud.app.data.db.ExitPointEntity
import com.readaloud.app.data.db.ParagraphEntity
import com.readaloud.app.data.db.PositionEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val container: AppContainer,
    val bookId: String,
    val chapterSeq: Int,
) : ViewModel() {

    private val repo = container.libraryRepository
    private val readerId = container.readerId

    private val _chapter = MutableStateFlow<ChapterMeta?>(null)
    val chapter: StateFlow<ChapterMeta?> = _chapter.asStateFlow()

    val paragraphs: StateFlow<List<ParagraphEntity>> = _chapter
        .flatMapLatest { chapter ->
            chapter?.let { repo.observeParagraphs(it.id) } ?: flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val position: StateFlow<PositionEntity?> = container.positionRepository
        .observe(readerId, bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 本章单独的续读落点，目录切走再回来不丢位置。 */
    val progress: StateFlow<ChapterProgressEntity?> =
        container.chapterProgressRepository.observe(readerId, bookId, chapterSeq)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val bookmarks: StateFlow<List<BookmarkEntity>> = container.bookmarkRepository
        .observeForBook(readerId, bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 本书最近 3 个退出点，和书签一起展示。 */
    val exitPoints: StateFlow<List<ExitPointEntity>> = container.exitPointRepository
        .observeForBook(readerId, bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val chapters: StateFlow<List<ChapterMeta>> = repo.observeChapters(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            _chapter.value = repo.chapter(bookId, chapterSeq)
        }
    }

    /** 进入章节时一次性读取落点，避免滚动中反复触发自动滚动。 */
    suspend fun initialParagraphSeq(): Int =
        container.chapterProgressRepository.get(readerId, bookId, chapterSeq)?.paragraphSeq ?: 0

    fun savePosition(paragraphSeq: Int) {
        container.applicationScope.launch { saveAt(chapterSeq, paragraphSeq) }
    }

    fun savePositionAt(targetChapterSeq: Int, paragraphSeq: Int) {
        container.applicationScope.launch { saveAt(targetChapterSeq, paragraphSeq) }
    }

    private suspend fun saveAt(targetChapterSeq: Int, paragraphSeq: Int) {
        container.positionRepository.save(readerId, bookId, targetChapterSeq, paragraphSeq)
        container.chapterProgressRepository.save(readerId, bookId, targetChapterSeq, paragraphSeq)
    }

    fun toggleBookmark(paragraphSeq: Int, excerpt: String) {
        container.applicationScope.launch {
            container.bookmarkRepository.toggle(readerId, bookId, chapterSeq, paragraphSeq, excerpt)
        }
    }

    fun removeBookmark(id: String) {
        container.applicationScope.launch { container.bookmarkRepository.remove(id) }
    }

    fun saveExitPoint(paragraphSeq: Int) {
        container.applicationScope.launch {
            container.exitPointRepository.save(readerId, bookId, chapterSeq, paragraphSeq)
        }
    }

    fun removeExitPoint(id: String) {
        container.applicationScope.launch { container.exitPointRepository.remove(id) }
    }
}
