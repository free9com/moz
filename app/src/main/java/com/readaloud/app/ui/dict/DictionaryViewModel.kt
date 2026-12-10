package com.readaloud.app.ui.dict

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.PronunciationEntity
import com.readaloud.app.text.PronunciationDictionary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DictionaryViewModel(
    private val container: AppContainer,
    val bookId: String,
) : ViewModel() {

    private val repo = container.pronunciationRepository

    val entries: StateFlow<List<PronunciationEntity>> = repo.observe(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _trace = MutableStateFlow<PronunciationDictionary.Trace?>(null)
    val trace: StateFlow<PronunciationDictionary.Trace?> = _trace.asStateFlow()

    fun add(surface: String, reading: String) {
        if (surface.isBlank() || reading.isBlank()) return
        viewModelScope.launch { repo.upsert(bookId, surface, reading) }
    }

    fun delete(surface: String) {
        viewModelScope.launch { repo.delete(bookId, surface) }
    }

    fun preview(text: String) {
        viewModelScope.launch { _trace.value = repo.trace(bookId, text) }
    }

    fun clearTrace() {
        _trace.value = null
    }
}
