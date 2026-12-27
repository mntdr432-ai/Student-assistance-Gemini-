package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AudioChunkEntity
import com.example.data.local.LectureEntity
import com.example.data.local.QuestionAnswerEntity
import com.example.data.local.StudyDocumentEntity
import com.example.domain.documents.DocxExporter
import com.example.domain.documents.StudyNoteMatch
import com.example.domain.documents.StudyNotesIndexer
import com.example.domain.documents.StudyNotesSearchEngine
import com.example.service.LectureForegroundService
import com.example.service.LectureSessionController
import com.example.service.RecordingPhase
import com.example.service.SessionRuntimeState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "LectureViewModel"

enum class AppTab {
    HOME,
    LIBRARY,
    TRANSCRIPT,
    HISTORY,
}

class LectureViewModel(application: Application) : AndroidViewModel(application) {
    private val controller = LectureSessionController.getInstance(application)
    private val repository = controller.repository

    val runtimeState: StateFlow<SessionRuntimeState> = controller.runtimeState
    val isOnline: StateFlow<Boolean> = controller.networkMonitor.isOnline

    val allLectures: StateFlow<List<LectureEntity>> = repository.allLectures
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allDocuments: StateFlow<List<StudyDocumentEntity>> = repository.allDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val indexedPageCount: StateFlow<Int> = repository.indexedPageCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val activeQueueCount: StateFlow<Int> = repository.activeQueueCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeLecture: StateFlow<LectureEntity?> = runtimeState
        .map { it.activeLectureId }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id != null) repository.observeLecture(id) else flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeChunks: StateFlow<List<AudioChunkEntity>> = runtimeState
        .map { it.activeLectureId }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id != null) repository.observeChunks(id) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeQAs: StateFlow<List<QuestionAnswerEntity>> = runtimeState
        .map { it.activeLectureId }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id != null) repository.observeQAs(id) else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTab = MutableStateFlow(AppTab.HOME)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _isIndexingDocument = MutableStateFlow(false)
    val isIndexingDocument: StateFlow<Boolean> = _isIndexingDocument.asStateFlow()

    private val _librarySearchQuery = MutableStateFlow("")
    val librarySearchQuery: StateFlow<String> = _librarySearchQuery.asStateFlow()

    private val _librarySearchResults = MutableStateFlow<List<StudyNoteMatch>>(emptyList())
    val librarySearchResults: StateFlow<List<StudyNoteMatch>> = _librarySearchResults.asStateFlow()

    private val _consentDismissed = MutableStateFlow(false)
    val consentDismissed: StateFlow<Boolean> = _consentDismissed.asStateFlow()

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun dismissConsentBanner() {
        _consentDismissed.value = true
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun showFeedback(message: String) {
        _feedbackMessage.value = message
    }

    fun clearSessionError() {
        controller.clearError()
    }

    fun startSmartLecture() {
        LectureForegroundService.start(getApplication())
    }

    fun togglePauseResume() {
        when (runtimeState.value.phase) {
            RecordingPhase.RECORDING -> LectureForegroundService.pause(getApplication())
            RecordingPhase.PAUSED -> LectureForegroundService.resume(getApplication())
            RecordingPhase.IDLE -> LectureForegroundService.start(getApplication())
        }
    }

    fun stopAndSaveLecture() {
        LectureForegroundService.stop(getApplication())
        _feedbackMessage.value = "تم إنهاء التسجيل وحفظ المحاضرة ومقاطعها بنجاح."
    }

    fun selectLecture(lectureId: Long, openTab: AppTab? = null) {
        controller.selectLecture(lectureId)
        if (openTab != null) {
            _selectedTab.value = openTab
        }
    }

    fun deleteLecture(lectureId: Long) {
        viewModelScope.launch {
            repository.deleteLecture(lectureId)
            if (runtimeState.value.activeLectureId == lectureId && runtimeState.value.phase == RecordingPhase.IDLE) {
                val next = repository.getLatestLecture()
                if (next != null) {
                    controller.selectLecture(next.id)
                }
            }
            _feedbackMessage.value = "تم حذف المحاضرة."
        }
    }

    fun submitQuestion(questionText: String) {
        val trimmed = questionText.trim()
        if (trimmed.isBlank()) return
        controller.askQuestionAutomatically(trimmed, runtimeState.value.activeLectureId)
    }

    fun selectQaForBox(qa: QuestionAnswerEntity) {
        controller.showQaInLiveBox(qa)
    }

    fun reanswerWithAi(qa: QuestionAnswerEntity) {
        controller.reanswerWithAiAssistant(qa)
    }

    fun retryFailedChunks(lectureId: Long) {
        controller.retryFailedChunks(lectureId)
        _feedbackMessage.value = "تمت جدولة إعادة معالجة المقاطع الفاشلة."
    }

    fun retrySingleChunk(chunkId: Long, lectureId: Long) {
        controller.retrySingleChunk(chunkId, lectureId)
    }

    fun saveLectureDetails(lectureId: Long, title: String, subject: String, transcript: String) {
        viewModelScope.launch {
            repository.updateLectureDetails(
                id = lectureId,
                title = title.trim().ifBlank { "محاضرة بدون عنوان" },
                subject = subject.trim(),
                transcript = transcript,
            )
            _feedbackMessage.value = "تم حفظ التعديلات والتفريغ النصي داخل التطبيق."
        }
    }

    fun polishTranscriptWithAi(lectureId: Long, rawTranscript: String, onUpdated: (String) -> Unit) {
        controller.polishTranscriptWithAi(lectureId, rawTranscript, onUpdated)
    }

    fun importStudyDocument(uri: Uri) {
        viewModelScope.launch {
            _isIndexingDocument.value = true
            try {
                // Keep persistable read permission if supported
                runCatching {
                    getApplication<Application>().contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val indexed = StudyNotesIndexer.indexDocument(getApplication(), uri)
                repository.addStudyDocumentWithPages(indexed.document, indexed.pages)
                _feedbackMessage.value =
                    "تمت فهرسة «${indexed.document.fileName}» (${indexed.pages.size} صفحة/قسم) بنجاح."
                if (_librarySearchQuery.value.isNotBlank()) {
                    searchLibrary(_librarySearchQuery.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Document indexing failed", e)
                _feedbackMessage.value = e.localizedMessage ?: "تعذر قراءة أو فهرسة الملف."
            } finally {
                _isIndexingDocument.value = false
            }
        }
    }

    fun deleteStudyDocument(docId: Long) {
        viewModelScope.launch {
            repository.deleteStudyDocument(docId)
            if (_librarySearchQuery.value.isNotBlank()) {
                searchLibrary(_librarySearchQuery.value)
            }
            _feedbackMessage.value = "تم حذف الملزمة من المكتبة."
        }
    }

    fun searchLibrary(query: String) {
        _librarySearchQuery.value = query
        viewModelScope.launch {
            if (query.trim().length < 2) {
                _librarySearchResults.value = emptyList()
                return@launch
            }
            val pages = repository.getAllStudyPages()
            _librarySearchResults.value = StudyNotesSearchEngine.searchMatches(query, pages, maxResults = 8)
        }
    }

    fun exportLectureToDocxUri(
        targetUri: Uri,
        lectureId: Long,
        currentTitle: String,
        currentSubject: String,
        currentTranscript: String,
    ) {
        viewModelScope.launch {
            try {
                val base = repository.getLecture(lectureId)
                    ?: LectureEntity(id = lectureId, title = currentTitle, subject = currentSubject, fullTranscript = currentTranscript)
                val updated = base.copy(
                    title = currentTitle.trim().ifBlank { base.title },
                    subject = currentSubject.trim(),
                    fullTranscript = currentTranscript,
                )
                repository.updateLectureDetails(updated.id, updated.title, updated.subject, updated.fullTranscript)
                val qas = repository.getQAsForLecture(lectureId)
                DocxExporter.exportToUri(getApplication(), targetUri, updated, qas)
                repository.updateExportedDocxUri(lectureId, targetUri.toString())
                _feedbackMessage.value = "تم تصدير المحاضرة بصيغة Word DOCX بنجاح."
            } catch (e: Exception) {
                Log.e(TAG, "DOCX export failed", e)
                _feedbackMessage.value = e.localizedMessage ?: "تعذر حفظ ملف Word DOCX."
            }
        }
    }

    fun shareLectureAsDocx(
        lectureId: Long,
        currentTitle: String,
        currentSubject: String,
        currentTranscript: String,
    ) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val base = repository.getLecture(lectureId)
                    ?: LectureEntity(id = lectureId, title = currentTitle, subject = currentSubject, fullTranscript = currentTranscript)
                val updated = base.copy(
                    title = currentTitle.trim().ifBlank { base.title },
                    subject = currentSubject.trim(),
                    fullTranscript = currentTranscript,
                )
                repository.updateLectureDetails(updated.id, updated.title, updated.subject, updated.fullTranscript)
                val qas = repository.getQAsForLecture(lectureId)
                val file = DocxExporter.exportToCacheFile(app, updated, qas)
                val contentUri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(Intent.EXTRA_SUBJECT, updated.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(shareIntent, "مشاركة ملف Word").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(chooser)
            } catch (e: Exception) {
                Log.e(TAG, "Share DOCX failed", e)
                _feedbackMessage.value = e.localizedMessage ?: "تعذر مشاركة ملف Word DOCX."
            }
        }
    }
}
