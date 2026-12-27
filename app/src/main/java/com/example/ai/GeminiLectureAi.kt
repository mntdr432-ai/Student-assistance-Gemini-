package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File

private const val TAG = "GeminiLectureAi"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_INLINE_AUDIO_BYTES = 18 * 1024 * 1024 // keep safely under 20MB

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ChunkAiResult(
    val transcript: String,
    val detectedQuestions: List<String>,
)

data class AiAnswerResult(
    val shortAnswer: String,
    val detailedExplanation: String,
)

class GeminiLectureAi {

    private val chunkAnalysisSchema = Schema.obj(
        properties = mapOf(
            "transcript" to Schema.string(
                description = "Exact verbatim Arabic transcript of speech in the audio chunk (preserving Modern Standard Arabic or Iraqi dialect). Empty string if silence/noise only.",
            ),
            "detectedQuestions" to Schema.array(
                items = Schema.string(),
                description = "Only real academic questions or exam prompts asked by the lecturer (e.g., تعريف، ما المقصود، ما الفرق، علل، عدد، اشرح، شنو يعني، ليش، شلون). Empty array if no academic question was asked. Ignore greetings and mic checks.",
            ),
        ),
    )

    private val answerSystemInstruction = content {
        text(
            "أنت مساعد دراسي جامعي ذكي باللغة العربية داخل تطبيق مساعد المحاضرة. " +
                "دورك الإجابة عن أسئلة المحاضر التي لم يُعثر عليها في ملازم الطالب. " +
                "اكتب دائماً باللغة العربية الواضحة والمنظمة وبأسلوب أكاديمي مختصر ومباشر. " +
                "ابدأ بإجابة مختصرة واضحة، ثم سطر جديد بعنوان «شرح إضافي:» عند الحاجة لنقاط توضيحية مختصرة. " +
                "لا تختلق روابط أو مراجع خارجية أو أسماء كتب غير مؤكدة."
        )
    }

    private fun createChunkModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = chunkAnalysisSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
        )

    private fun createAnswerModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = answerSystemInstruction,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
        )

    private val primaryChunkModel by lazy {
        createChunkModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackChunkModel by lazy {
        createChunkModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private val primaryAnswerModel by lazy {
        createAnswerModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackAnswerModel by lazy {
        createAnswerModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    /**
     * Transcribes an actual recorded WAV audio chunk in Arabic (including Iraqi dialect)
     * and extracts any genuine academic questions asked by the lecturer.
     */
    suspend fun transcribeAndDetectQuestions(wavFile: File): ChunkAiResult = withContext(Dispatchers.IO) {
        if (!wavFile.exists() || wavFile.length() <= 44L) {
            return@withContext ChunkAiResult(transcript = "", detectedQuestions = emptyList())
        }
        if (wavFile.length() > MAX_INLINE_AUDIO_BYTES) {
            throw IllegalStateException("حجم المقطع الصوتي يتجاوز الحد المسموح للتحليل الفوري.")
        }

        val audioBytes = wavFile.readBytes()
        val prompt = content {
            inlineData(audioBytes, "audio/wav")
            text(
                "فرّغ هذا المقطع الصوتي من محاضرة جامعية باللغة العربية بدقة (بما في ذلك اللهجة العراقية إن وُجدت). " +
                    "إذا كان المقطع صامتاً أو ضوضاء فقط، أعد نصاً فارغاً. " +
                    "واستخرج فقط الأسئلة الأكاديمية الحقيقية التي يطرحها المحاضر مثل: عرّف، ما المقصود، ما الفرق بين، علل، عدد، اشرح، شنو يعني، ليش، شلون."
            )
        }

        val jsonText = runWithFallback(primaryChunkModel, fallbackChunkModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("أعاد نموذج الذكاء الاصطناعي استجابة فارغة للمقطع الصوتي.")
        }

        val json = JSONObject(jsonText)
        val transcript = json.optString("transcript", "").trim()
        val questionsArray = json.optJSONArray("detectedQuestions")
        val questions = buildList {
            if (questionsArray != null) {
                for (i in 0 until questionsArray.length()) {
                    val q = questionsArray.optString(i).trim()
                    if (q.length >= 6) add(q)
                }
            }
        }
        ChunkAiResult(transcript = transcript, detectedQuestions = questions)
    }

    /**
     * Streams a structured Arabic answer from the AI Assistant when no sufficient match
     * exists in the student's PDF/DOCX study notes.
     */
    suspend fun streamAnswer(
        question: String,
        lectureContext: String,
        onPartialText: (String) -> Unit,
    ): AiAnswerResult {
        val contextSnippet = lectureContext.takeLast(900).trim()
        val promptText = buildString {
            append("السؤال الذي طرحه المحاضر:\n")
            append(question)
            if (contextSnippet.isNotBlank()) {
                append("\n\nسياق مختصر من كلام المحاضر الأخير:\n")
                append(contextSnippet)
            }
            append("\n\nأجب باللغة العربية بشكل واضح ومختصر أولاً، ثم أضف سطراً يبدأ بعبارة «شرح إضافي:» لتوضيح النقاط المهمة أو الأمثلة.")
        }

        val fullText = runWithFallback(primaryAnswerModel, fallbackAnswerModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptText).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            buffer.toString().trim()
        }

        if (fullText.isBlank()) {
            throw IllegalStateException("أعاد مساعد الذكاء الاصطناعي إجابة فارغة.")
        }

        val splitMarker = "شرح إضافي:"
        val markerIndex = fullText.indexOf(splitMarker)
        return if (markerIndex > 0) {
            AiAnswerResult(
                shortAnswer = fullText.substring(0, markerIndex).trim(),
                detailedExplanation = fullText.substring(markerIndex + splitMarker.length).trim(),
            )
        } else {
            val firstLineBreak = fullText.indexOf('\n')
            if (firstLineBreak in 20..260) {
                AiAnswerResult(
                    shortAnswer = fullText.substring(0, firstLineBreak).trim(),
                    detailedExplanation = fullText.substring(firstLineBreak + 1).trim(),
                )
            } else {
                AiAnswerResult(
                    shortAnswer = fullText,
                    detailedExplanation = "",
                )
            }
        }
    }

    /**
     * Organizes and cleans raw lecture transcript text into structured Arabic paragraphs for Word export.
     */
    suspend fun streamCleanedTranscript(
        rawTranscript: String,
        onPartialText: (String) -> Unit,
    ): String {
        val prompt = """
            رتّب التفريغ النصي التالي لمحاضرة جامعية باللغة العربية في فقرات واضحة ومنظمة مع علامات الترقيم الصحيحة وإزالة الكلمات المكررة فقط دون اختلاق أو إضافة معلومات جديدة من خارج النص:

            $rawTranscript
        """.trimIndent()

        return runWithFallback(primaryAnswerModel, fallbackAnswerModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            buffer.toString().trim()
        }
    }
}
