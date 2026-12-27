package com.example.service

import android.content.Context
import android.util.Log
import com.example.ai.GeminiLectureAi
import com.example.data.LectureRepository
import com.example.data.local.AnswerSourceType
import com.example.data.local.AudioChunkEntity
import com.example.data.local.ChunkStatus
import com.example.data.local.LectureDatabase
import com.example.data.local.LectureEntity
import com.example.data.local.LectureStatus
import com.example.data.local.QuestionAnswerEntity
import com.example.domain.documents.StudyNotesSearchEngine
import com.example.domain.nlp.ArabicTextNormalizer
import com.example.domain.nlp.QuestionDetector
import com.example.domain.nlp.TranscriptMerger
import com.example.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "LectureSessionCtrl"

enum class RecordingPhase {
    IDLE,
    RECORDING,
    PAUSED,
}

data class LiveAnswerBoxState(
    val questionId: Long? = null,
    val questionText: String = "",
    val shortAnswer: String = "",
    val detailedExplanation: String = "",
    val sourceType: String = AnswerSourceType.UNANSWERED,
    val sourceFileName: String? = null,
    val pageNumber: Int? = null,
    val supportingSnippet: String? = null,
    val isLoading: Boolean = false,
    val isStreaming: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

data class SessionRuntimeState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val activeLectureId: Long? = null,
    val elapsedMs: Long = 0L,
    val amplitude: Float = 0f,
    val processingChunkIndex: Int? = null,
    val lastError: String? = null,
    val isPolishingTranscript: Boolean = false,
    val liveAnswerBox: LiveAnswerBoxState = LiveAnswerBoxState(),
)

/**
 * Process-wide controller shared between [LectureForegroundService] and ViewModels.
 * Keeps audio recording decoupled from transcription, note search, and AI streaming.
 */
class LectureSessionController private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val database = LectureDatabase.getInstance(appContext)
    val repository = LectureRepository(
        lectureDao = database.lectureDao(),
        chunkDao = database.audioChunkDao(),
        qaDao = database.questionAnswerDao(),
        docDao = database.studyDocumentDao(),
    )
    val networkMonitor = NetworkMonitor(appContext)
    val geminiAi = GeminiLectureAi()

    private val _runtimeState = MutableStateFlow(SessionRuntimeState())
    val runtimeState: StateFlow<SessionRuntimeState> = _runtimeState.asStateFlow()

    private val queueSignal = Channel<Unit>(Channel.CONFLATED)

    init {
        // Recover any chunks interrupted during process kill and resume queue processing
        scope.launch {
            repository.resetStuckProcessingChunks()
            val latest = repository.getLatestLecture()
            if (latest != null && _runtimeState.value.activeLectureId == null) {
                _runtimeState.update { it.copy(activeLectureId = latest.id, elapsedMs = latest.durationMs) }
                // Restore latest Q&A in the live box
                val qas = repository.getQAsForLecture(latest.id)
                qas.lastOrNull()?.let { qa ->
                    showQaInLiveBox(qa)
                }
            }
            triggerQueueWorker()
        }

        // Start independent background chunk-processing worker
        scope.launch {
            for (signal in queueSignal) {
                processPendingChunksSequentially()
            }
        }

        // Retry queue when internet comes back online
        scope.launch {
            var wasOnline = networkMonitor.isOnline.value
            networkMonitor.isOnline.collect { isOnline ->
                if (isOnline && !wasOnline) {
                    triggerQueueWorker()
                }
                wasOnline = isOnline
            }
        }
    }

    fun getRecordingsDir(lectureId: Long): File {
        return File(appContext.filesDir, "recordings/lecture_$lectureId").apply { mkdirs() }
    }

    suspend fun createOrGetActiveLectureForRecording(): LectureEntity {
        val currentId = _runtimeState.value.activeLectureId
        if (currentId != null && _runtimeState.value.phase == RecordingPhase.PAUSED) {
            val existing = repository.getLecture(currentId)
            if (existing != null) return existing
        }

        val timestampLabel = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date())
        val tempLecture = LectureEntity(
            title = "محاضرة $timestampLabel",
            subject = "",
            startedAt = System.currentTimeMillis(),
            status = LectureStatus.RECORDING,
        )
        val id = repository.createLecture(tempLecture)
        val fullAudioFile = File(getRecordingsDir(id), "lecture_${id}_full.wav")
        val updated = tempLecture.copy(id = id, fullAudioPath = fullAudioFile.absolutePath)
        repository.updateLectureDetails(id, updated.title, updated.subject, updated.fullTranscript)
        database.lectureDao().updateLecture(updated)
        _runtimeState.update {
            it.copy(
                activeLectureId = id,
                elapsedMs = 0L,
                lastError = null,
                liveAnswerBox = LiveAnswerBoxState(),
            )
        }
        return updated
    }

    fun selectLecture(lectureId: Long) {
        scope.launch {
            val lecture = repository.getLecture(lectureId) ?: return@launch
            val qas = repository.getQAsForLecture(lectureId)
            _runtimeState.update {
                it.copy(
                    activeLectureId = lecture.id,
                    elapsedMs = if (it.phase == RecordingPhase.IDLE) lecture.durationMs else it.elapsedMs,
                    lastError = null,
                )
            }
            val latestQa = qas.lastOrNull()
            if (latestQa != null) {
                showQaInLiveBox(latestQa)
            } else {
                _runtimeState.update { it.copy(liveAnswerBox = LiveAnswerBoxState()) }
            }
        }
    }

    fun updateRecordingPhase(phase: RecordingPhase, lectureId: Long? = null, elapsedMs: Long? = null) {
        _runtimeState.update { state ->
            state.copy(
                phase = phase,
                activeLectureId = lectureId ?: state.activeLectureId,
                elapsedMs = elapsedMs ?: state.elapsedMs,
                amplitude = if (phase == RecordingPhase.RECORDING) state.amplitude else 0f,
            )
        }
        val id = lectureId ?: _runtimeState.value.activeLectureId ?: return
        val duration = elapsedMs ?: _runtimeState.value.elapsedMs
        scope.launch {
            val dbStatus = when (phase) {
                RecordingPhase.RECORDING -> LectureStatus.RECORDING
                RecordingPhase.PAUSED -> LectureStatus.PAUSED
                RecordingPhase.IDLE -> LectureStatus.COMPLETED
            }
            val endedAt = if (phase == RecordingPhase.IDLE) System.currentTimeMillis() else null
            repository.updateLectureState(id, dbStatus, duration, endedAt)
        }
    }

    fun updateLiveAudioMetrics(elapsedMs: Long, amplitude: Float) {
        _runtimeState.update { it.copy(elapsedMs = elapsedMs, amplitude = amplitude.coerceIn(0f, 1f)) }
    }

    fun reportError(message: String) {
        _runtimeState.update { it.copy(lastError = message) }
    }

    fun clearError() {
        _runtimeState.update { it.copy(lastError = null) }
    }

    suspend fun enqueueRecordedChunk(
        lectureId: Long,
        sequenceIndex: Int,
        file: File,
        startOffsetMs: Long,
        durationMs: Long,
    ) {
        if (!file.exists() || file.length() <= 44L) return
        val chunk = AudioChunkEntity(
            lectureId = lectureId,
            sequenceIndex = sequenceIndex,
            filePath = file.absolutePath,
            startOffsetMs = startOffsetMs,
            durationMs = durationMs,
            status = ChunkStatus.PENDING,
        )
        repository.addChunk(chunk)
        triggerQueueWorker()
    }

    fun triggerQueueWorker() {
        queueSignal.trySend(Unit)
    }

    fun retryFailedChunks(lectureId: Long) {
        scope.launch {
            repository.retryFailedChunksForLecture(lectureId)
            _runtimeState.update { it.copy(lastError = null) }
            triggerQueueWorker()
        }
    }

    fun retrySingleChunk(chunkId: Long, lectureId: Long) {
        scope.launch {
            repository.retrySingleChunk(chunkId, lectureId)
            _runtimeState.update { it.copy(lastError = null) }
            triggerQueueWorker()
        }
    }

    /**
     * Submits a question manually typed by the student OR detected by the lecturer audio pipeline.
     * NEVER pauses or stops audio recording.
     */
    fun askQuestionAutomatically(questionText: String, targetLectureId: Long? = null) {
        scope.launch {
            val lectureId = targetLectureId
                ?: _runtimeState.value.activeLectureId
                ?: createPlaceholderLectureForManualQuestion()
            handleDetectedQuestion(lectureId, questionText, allowDuplicateForManual = true)
        }
    }

    fun reanswerWithAiAssistant(qa: QuestionAnswerEntity) {
        scope.launch {
            if (!networkMonitor.checkCurrentlyOnline()) {
                _runtimeState.update {
                    it.copy(
                        liveAnswerBox = LiveAnswerBoxState(
                            questionId = qa.id,
                            questionText = qa.questionText,
                            sourceType = AnswerSourceType.UNANSWERED,
                            errorMessage = "لا يوجد اتصال بالإنترنت حالياً لاستخدام مساعد الذكاء الاصطناعي.",
                        ),
                    )
                }
                return@launch
            }
            val lecture = repository.getLecture(qa.lectureId)
            streamAiAnswerIntoBox(
                qaId = qa.id,
                lectureId = qa.lectureId,
                question = qa.questionText,
                normalizedKey = qa.normalizedKey,
                lectureContext = lecture?.fullTranscript.orEmpty(),
            )
        }
    }

    fun polishTranscriptWithAi(lectureId: Long, currentText: String, onUpdated: (String) -> Unit) {
        if (currentText.isBlank()) return
        scope.launch {
            if (!networkMonitor.checkCurrentlyOnline()) {
                reportError("لا يوجد اتصال بالإنترنت لتنظيم النص بالذكاء الاصطناعي. يمكنك التعديل والتصدير إلى Word دون إنترنت.")
                return@launch
            }
            _runtimeState.update { it.copy(isPolishingTranscript = true, lastError = null) }
            try {
                val polished = geminiAi.streamCleanedTranscript(currentText) { partial ->
                    onUpdated(partial)
                }
                if (polished.isNotBlank()) {
                    repository.updateLectureTranscript(lectureId, polished)
                    onUpdated(polished)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Transcript polish failed", e)
                reportError(e.localizedMessage ?: "تعذر تنظيم التفريغ النصي بالذكاء الاصطناعي.")
            } finally {
                _runtimeState.update { it.copy(isPolishingTranscript = false) }
            }
        }
    }

    private suspend fun createPlaceholderLectureForManualQuestion(): Long {
        val label = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date())
        val id = repository.createLecture(
            LectureEntity(
                title = "جلسة أسئلة $label",
                status = LectureStatus.COMPLETED,
                startedAt = System.currentTimeMillis(),
                endedAt = System.currentTimeMillis(),
            ),
        )
        _runtimeState.update { it.copy(activeLectureId = id) }
        return id
    }

    private suspend fun processPendingChunksSequentially() {
        while (true) {
            val next = repository.getNextPendingChunk() ?: break

            if (!networkMonitor.checkCurrentlyOnline()) {
                // Keep chunk safely saved as FAILED so user sees status and can retry once online
                repository.markChunkFailed(
                    chunkId = next.id,
                    lectureId = next.lectureId,
                    error = "لا يوجد اتصال بالإنترنت. محفوظ على الجهاز لإعادة التفريغ لاحقاً.",
                )
                continue
            }

            _runtimeState.update { it.copy(processingChunkIndex = next.sequenceIndex) }
            repository.updateChunkStatus(next.id, next.lectureId, ChunkStatus.PROCESSING)

            try {
                val wavFile = File(next.filePath)
                if (!wavFile.exists() || wavFile.length() <= 44L) {
                    repository.markChunkFailed(next.id, next.lectureId, "ملف المقطع الصوتي غير موجود أو فارغ.")
                    continue
                }

                val aiResult = geminiAi.transcribeAndDetectQuestions(wavFile)
                val cleanTranscript = aiResult.transcript.trim()
                repository.markChunkDone(next.id, next.lectureId, cleanTranscript)

                if (cleanTranscript.isNotBlank()) {
                    val lecture = repository.getLecture(next.lectureId)
                    val merged = TranscriptMerger.merge(lecture?.fullTranscript.orEmpty(), cleanTranscript)
                    repository.updateLectureTranscript(next.lectureId, merged)
                }

                // Combine AI-extracted questions + local Iraqi/MSA QuestionDetector
                val combinedQuestions = (aiResult.detectedQuestions + QuestionDetector.extractQuestionsFromText(cleanTranscript))
                    .map { it.trim() }
                    .filter { it.length >= 6 }

                for (question in combinedQuestions) {
                    handleDetectedQuestion(
                        lectureId = next.lectureId,
                        rawQuestion = question,
                        allowDuplicateForManual = false,
                    )
                }
            } catch (e: CancellationException) {
                repository.updateChunkStatus(next.id, next.lectureId, ChunkStatus.PENDING)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chunk ${next.sequenceIndex} processing failed", e)
                val friendlyError = e.localizedMessage?.take(180)
                    ?: "تعذر تفريغ المقطع الصوتي. سيظل محفوظاً لإعادة المحاولة."
                repository.markChunkFailed(next.id, next.lectureId, friendlyError)
                _runtimeState.update { it.copy(lastError = friendlyError) }
            } finally {
                _runtimeState.update { it.copy(processingChunkIndex = null) }
            }
        }
    }

    private suspend fun handleDetectedQuestion(
        lectureId: Long,
        rawQuestion: String,
        allowDuplicateForManual: Boolean,
    ) {
        val cleanQuestion = rawQuestion.trim()
        if (cleanQuestion.length < 4) return

        val normalizedKey = ArabicTextNormalizer.normalize(cleanQuestion)
        if (!allowDuplicateForManual) {
            val existingKeys = repository.getAllQAsForDedup(lectureId).map { it.normalizedKey }
            if (QuestionDetector.isDuplicateOfAny(cleanQuestion, existingKeys)) {
                return
            }
        }

        // Immediately display detected question while searching notes
        _runtimeState.update {
            it.copy(
                liveAnswerBox = LiveAnswerBoxState(
                    questionText = cleanQuestion,
                    isLoading = true,
                    statusMessage = "جارٍ البحث في ملازم الطالب أولاً...",
                ),
            )
        }

        // STEP 1: Search student's indexed PDF & DOCX notes FIRST (works offline!)
        val pages = repository.getAllStudyPages()
        val match = StudyNotesSearchEngine.searchBestMatch(cleanQuestion, pages)

        if (match != null) {
            val qa = QuestionAnswerEntity(
                lectureId = lectureId,
                questionText = cleanQuestion,
                normalizedKey = normalizedKey,
                sourceType = AnswerSourceType.STUDY_NOTE,
                shortAnswer = match.shortAnswer,
                detailedExplanation = "",
                sourceFileName = match.fileName,
                pageNumber = match.pageNumber,
                supportingSnippet = match.supportingSnippet,
                confidenceNote = "مطابقة من الملزمة",
            )
            val savedId = repository.insertQA(qa)
            showQaInLiveBox(qa.copy(id = savedId))
            return
        }

        // STEP 2: Not found in study notes -> Save placeholder & answer via AI Assistant (if online)
        val placeholder = QuestionAnswerEntity(
            lectureId = lectureId,
            questionText = cleanQuestion,
            normalizedKey = normalizedKey,
            sourceType = AnswerSourceType.UNANSWERED,
            shortAnswer = "",
            detailedExplanation = "",
            confidenceNote = "لم يُعثر على إجابة كافية في الملازم",
        )
        val qaId = repository.insertQA(placeholder)

        if (!networkMonitor.checkCurrentlyOnline()) {
            _runtimeState.update {
                it.copy(
                    liveAnswerBox = LiveAnswerBoxState(
                        questionId = qaId,
                        questionText = cleanQuestion,
                        sourceType = AnswerSourceType.UNANSWERED,
                        statusMessage = "لم يُعثر على إجابة في الملازم، ولا يوجد إنترنت حالياً لاستدعاء مساعد الذكاء الاصطناعي.",
                    ),
                )
            }
            return
        }

        val lecture = repository.getLecture(lectureId)
        streamAiAnswerIntoBox(
            qaId = qaId,
            lectureId = lectureId,
            question = cleanQuestion,
            normalizedKey = normalizedKey,
            lectureContext = lecture?.fullTranscript.orEmpty(),
        )
    }

    private suspend fun streamAiAnswerIntoBox(
        qaId: Long,
        lectureId: Long,
        question: String,
        normalizedKey: String,
        lectureContext: String,
    ) {
        _runtimeState.update {
            it.copy(
                liveAnswerBox = LiveAnswerBoxState(
                    questionId = qaId,
                    questionText = question,
                    sourceType = AnswerSourceType.AI_ASSISTANT,
                    isLoading = true,
                    isStreaming = false,
                    statusMessage = "لم يُعثر في الملزمة — جارٍ الكتابة بواسطة مساعد الذكاء الاصطناعي...",
                ),
            )
        }

        try {
            val aiResult = geminiAi.streamAnswer(
                question = question,
                lectureContext = lectureContext,
                onPartialText = { partial ->
                    _runtimeState.update {
                        it.copy(
                            liveAnswerBox = LiveAnswerBoxState(
                                questionId = qaId,
                                questionText = question,
                                shortAnswer = partial,
                                sourceType = AnswerSourceType.AI_ASSISTANT,
                                isLoading = false,
                                isStreaming = true,
                                statusMessage = "إجابة من مساعد الذكاء الاصطناعي (خارج الملزمة)",
                            ),
                        )
                    }
                },
            )

            val updatedQa = QuestionAnswerEntity(
                id = qaId,
                lectureId = lectureId,
                questionText = question,
                normalizedKey = normalizedKey,
                sourceType = AnswerSourceType.AI_ASSISTANT,
                shortAnswer = aiResult.shortAnswer,
                detailedExplanation = aiResult.detailedExplanation,
                sourceFileName = null,
                pageNumber = null,
                supportingSnippet = null,
                confidenceNote = "مساعد الذكاء الاصطناعي (خارج ملازم الطالب)",
            )
            repository.updateQA(updatedQa)
            showQaInLiveBox(updatedQa)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI assistant answer failed", e)
            val err = e.localizedMessage?.take(180) ?: "تعذر الحصول على إجابة من مساعد الذكاء الاصطناعي."
            _runtimeState.update {
                it.copy(
                    liveAnswerBox = LiveAnswerBoxState(
                        questionId = qaId,
                        questionText = question,
                        sourceType = AnswerSourceType.UNANSWERED,
                        isLoading = false,
                        isStreaming = false,
                        errorMessage = err,
                    ),
                )
            }
        }
    }

    fun showQaInLiveBox(qa: QuestionAnswerEntity) {
        _runtimeState.update {
            it.copy(
                liveAnswerBox = LiveAnswerBoxState(
                    questionId = qa.id,
                    questionText = qa.questionText,
                    shortAnswer = qa.shortAnswer,
                    detailedExplanation = qa.detailedExplanation,
                    sourceType = qa.sourceType,
                    sourceFileName = qa.sourceFileName,
                    pageNumber = qa.pageNumber,
                    supportingSnippet = qa.supportingSnippet,
                    isLoading = false,
                    isStreaming = false,
                    statusMessage = when (qa.sourceType) {
                        AnswerSourceType.STUDY_NOTE -> "تمت المطابقة مباشرة من ملازمك"
                        AnswerSourceType.AI_ASSISTANT -> "إجابة من مساعد الذكاء الاصطناعي (خارج الملزمة)"
                        else -> qa.confidenceNote
                    },
                ),
            )
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: LectureSessionController? = null

        fun getInstance(context: Context): LectureSessionController {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LectureSessionController(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
