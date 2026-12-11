package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.TranslationRepository
import com.example.data.ai.TranslationResult
import com.example.data.ai.TranslationTone
import com.example.data.remote.CloudTranslation
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "TranslatorViewModel"

sealed interface TranslationUiState {
    data object Idle : TranslationUiState
    data class Translating(
        val receivedChars: Int = 0,
        val partialEnglish: String = ""
    ) : TranslationUiState
    data class Success(
        val result: TranslationResult,
        val historyId: String,
        val isSaved: Boolean
    ) : TranslationUiState
    data class Error(val message: String) : TranslationUiState
}

sealed interface HistoryUiState {
    data object Loading : HistoryUiState
    data class Success(
        val items: List<CloudTranslation>,
        val totalCount: Int
    ) : HistoryUiState
    data class Error(val message: String) : HistoryUiState
}

data class QuickPhrase(
    val languageLabel: String,
    val text: String
)

val DEFAULT_QUICK_PHRASES = listOf(
    QuickPhrase("Japanese", "すみません、一番近い駅はどこですか？"),
    QuickPhrase("Spanish", "¿Me podría traer la cuenta, por favor?"),
    QuickPhrase("French", "C’est une journée magnifique pour se promener."),
    QuickPhrase("Arabic", "أين أقرب صيدلية من فضلك؟"),
    QuickPhrase("Korean", "이 근처에 맛있는 식당을 추천해 주세요."),
    QuickPhrase("German", "Entschuldigung, wie komme ich zum Flughafen?")
)

class TranslatorViewModel(
    private val repository: TranslationRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _selectedTone = MutableStateFlow(TranslationTone.NATURAL)
    val selectedTone: StateFlow<TranslationTone> = _selectedTone.asStateFlow()

    private val _selectedImage = MutableStateFlow<Bitmap?>(null)
    val selectedImage: StateFlow<Bitmap?> = _selectedImage.asStateFlow()

    private val _uiState = MutableStateFlow<TranslationUiState>(TranslationUiState.Idle)
    val uiState: StateFlow<TranslationUiState> = _uiState.asStateFlow()

    private val _historySearchQuery = MutableStateFlow("")
    val historySearchQuery: StateFlow<String> = _historySearchQuery.asStateFlow()

    private val _savedOnlyFilter = MutableStateFlow(false)
    val savedOnlyFilter: StateFlow<Boolean> = _savedOnlyFilter.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val historyUiState: StateFlow<HistoryUiState> = combine(
        repository.observeHistory(currentUserId),
        _historySearchQuery,
        _savedOnlyFilter
    ) { items, query, savedOnly ->
        val trimmedQuery = query.trim().lowercase()
        val filtered = items.filter { item ->
            val matchesSaved = !savedOnly || item.saved
            val matchesQuery = trimmedQuery.isEmpty() ||
                item.sourceText.lowercase().contains(trimmedQuery) ||
                item.englishTranslation.lowercase().contains(trimmedQuery) ||
                item.detectedLanguage.lowercase().contains(trimmedQuery)
            matchesSaved && matchesQuery
        }
        HistoryUiState.Success(items = filtered, totalCount = items.size) as HistoryUiState
    }.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing cloud translation history", rootError)
        emit(HistoryUiState.Error(rootError.localizedMessage ?: "Failed to load synced phrasebook."))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HistoryUiState.Loading
    )

    private var activeTranslationJob: Job? = null
    private var pendingSaveJob: Job? = null

    fun onInputTextChanged(text: String) {
        _inputText.value = text.take(5000)
        if (text.isBlank() && _selectedImage.value == null && _uiState.value is TranslationUiState.Error) {
            _uiState.value = TranslationUiState.Idle
        }
    }

    fun selectTone(tone: TranslationTone) {
        if (_selectedTone.value == tone) return
        _selectedTone.value = tone
        if (_inputText.value.isNotBlank() || _selectedImage.value != null) {
            translateCurrentInput()
        }
    }

    fun setImageForTranslation(bitmap: Bitmap) {
        _selectedImage.value = bitmap
        translateCurrentInput()
    }

    fun clearSelectedImage() {
        _selectedImage.value = null
        if (_inputText.value.isBlank()) {
            _uiState.value = TranslationUiState.Idle
        }
    }

    fun clearAllInput() {
        activeTranslationJob?.cancel()
        _inputText.value = ""
        _selectedImage.value = null
        _uiState.value = TranslationUiState.Idle
    }

    fun applyQuickPhrase(phrase: QuickPhrase) {
        _selectedImage.value = null
        _inputText.value = phrase.text
        translateCurrentInput()
    }

    fun applyVoiceInput(spokenText: String) {
        _selectedImage.value = null
        _inputText.value = spokenText.take(5000)
        translateCurrentInput()
    }

    fun translateCurrentInput() {
        val image = _selectedImage.value
        val text = _inputText.value.trim()
        if (image == null && text.isBlank()) {
            _uiState.value = TranslationUiState.Idle
            return
        }

        val tone = _selectedTone.value
        activeTranslationJob?.cancel()
        activeTranslationJob = viewModelScope.launch {
            _uiState.value = TranslationUiState.Translating()
            try {
                val result = if (image != null) {
                    repository.translateImage(
                        bitmap = image,
                        optionalContext = text,
                        tone = tone,
                        onStreamUpdate = { chars, partial ->
                            _uiState.value = TranslationUiState.Translating(
                                receivedChars = chars,
                                partialEnglish = partial
                            )
                        }
                    )
                } else {
                    repository.translateText(
                        sourceText = text,
                        tone = tone,
                        onStreamUpdate = { chars, partial ->
                            _uiState.value = TranslationUiState.Translating(
                                receivedChars = chars,
                                partialEnglish = partial
                            )
                        }
                    )
                }

                val historyId = if (result.languageCode != "NA") {
                    repository.allocateTranslationId(currentUserId)
                } else {
                    ""
                }

                // Show English translation immediately without blocking on Firestore server ACK.
                _uiState.value = TranslationUiState.Success(
                    result = result,
                    historyId = historyId,
                    isSaved = false
                )

                if (historyId.isNotBlank()) {
                    pendingSaveJob = viewModelScope.launch {
                        repository.saveTranslation(currentUserId, historyId, result).onFailure { err ->
                            Log.w(TAG, "Background cloud sync failed", err)
                            val current = _uiState.value
                            if (current is TranslationUiState.Success && current.historyId == historyId) {
                                _uiState.value = current.copy(historyId = "", isSaved = false)
                            }
                            _events.tryEmit("Translated, but cloud sync failed.")
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Translation timed out after fallback attempt", e)
                _uiState.value = TranslationUiState.Error(
                    "Translation timed out. Please check your connection and try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Translation failed", e)
                _uiState.value = TranslationUiState.Error(
                    e.localizedMessage ?: "Unable to complete translation right now."
                )
            }
        }
    }

    fun toggleCurrentSaved() {
        val current = _uiState.value as? TranslationUiState.Success ?: return
        if (current.historyId.isBlank()) return
        val nextSaved = !current.isSaved
        _uiState.value = current.copy(isSaved = nextSaved)
        viewModelScope.launch {
            pendingSaveJob?.join()
            repository.setSaved(currentUserId, current.historyId, nextSaved).onFailure { err ->
                _uiState.value = current
                _events.tryEmit(err.localizedMessage ?: "Could not update bookmark.")
            }
        }
    }

    fun toggleHistoryItemSaved(item: CloudTranslation) {
        if (item.id.isBlank()) return
        val nextSaved = !item.saved
        viewModelScope.launch {
            repository.setSaved(currentUserId, item.id, nextSaved).onSuccess {
                val current = _uiState.value
                if (current is TranslationUiState.Success && current.historyId == item.id) {
                    _uiState.value = current.copy(isSaved = nextSaved)
                }
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Could not update bookmark.")
            }
        }
    }

    fun deleteHistoryItem(id: String) {
        if (id.isBlank()) return
        viewModelScope.launch {
            repository.deleteById(currentUserId, id).onSuccess {
                val current = _uiState.value
                if (current is TranslationUiState.Success && current.historyId == id) {
                    _uiState.value = current.copy(historyId = "", isSaved = false)
                }
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Could not delete translation.")
            }
        }
    }

    fun clearUnsavedHistory() {
        viewModelScope.launch {
            repository.clearUnsaved(currentUserId).onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Could not clear unsaved items.")
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _historySearchQuery.value = query
    }

    fun setSavedOnlyFilter(savedOnly: Boolean) {
        _savedOnlyFilter.value = savedOnly
    }

    fun loadHistoryItemIntoTranslator(item: CloudTranslation) {
        activeTranslationJob?.cancel()
        _selectedImage.value = null
        _inputText.value = item.sourceText
        val matchedTone = TranslationTone.entries.firstOrNull {
            it.apiLabel.equals(item.tone, ignoreCase = true)
        } ?: TranslationTone.NATURAL
        _selectedTone.value = matchedTone
        _uiState.value = TranslationUiState.Success(
            result = TranslationResult(
                detectedLanguage = item.detectedLanguage,
                languageCode = item.languageCode,
                extractedSourceText = item.sourceText,
                englishTranslation = item.englishTranslation,
                pronunciationGuide = item.pronunciationGuide,
                nuanceNote = item.nuanceNote,
                alternativePhrasing = item.alternativePhrasing,
                tone = matchedTone,
                isImageTranslation = item.imageTranslation
            ),
            historyId = item.id,
            isSaved = item.saved
        )
    }
}
