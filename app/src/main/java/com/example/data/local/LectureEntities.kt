package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object LectureStatus {
    const val RECORDING = "RECORDING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
}

object ChunkStatus {
    const val PENDING = "PENDING"
    const val PROCESSING = "PROCESSING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

object AnswerSourceType {
    const val STUDY_NOTE = "STUDY_NOTE"
    const val AI_ASSISTANT = "AI_ASSISTANT"
    const val UNANSWERED = "UNANSWERED"
}

@Entity(tableName = "lectures")
data class LectureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val subject: String = "",
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val durationMs: Long = 0L,
    val status: String = LectureStatus.RECORDING,
    val fullTranscript: String = "",
    val fullAudioPath: String = "",
    val chunkCount: Int = 0,
    val processedChunkCount: Int = 0,
    val failedChunkCount: Int = 0,
    val exportedDocxUri: String? = null,
)

@Entity(
    tableName = "audio_chunks",
    foreignKeys = [
        ForeignKey(
            entity = LectureEntity::class,
            parentColumns = ["id"],
            childColumns = ["lectureId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("lectureId"), Index("status")],
)
data class AudioChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val lectureId: Long,
    val sequenceIndex: Int,
    val filePath: String,
    val startOffsetMs: Long,
    val durationMs: Long,
    val status: String = ChunkStatus.PENDING,
    val transcriptText: String = "",
    val retryCount: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "question_answers",
    foreignKeys = [
        ForeignKey(
            entity = LectureEntity::class,
            parentColumns = ["id"],
            childColumns = ["lectureId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("lectureId"), Index("normalizedKey")],
)
data class QuestionAnswerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val lectureId: Long,
    val questionText: String,
    val normalizedKey: String,
    val sourceType: String = AnswerSourceType.UNANSWERED,
    val shortAnswer: String = "",
    val detailedExplanation: String = "",
    val sourceFileName: String? = null,
    val pageNumber: Int? = null,
    val supportingSnippet: String? = null,
    val confidenceNote: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "study_documents")
data class StudyDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val fileName: String,
    val fileType: String, // PDF or DOCX
    val uriString: String,
    val pageCount: Int = 0,
    val sizeBytes: Long = 0L,
    val indexedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "study_pages",
    foreignKeys = [
        ForeignKey(
            entity = StudyDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class StudyPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val documentId: Long,
    val fileName: String,
    val pageNumber: Int,
    val heading: String = "",
    val contentText: String,
    val normalizedText: String,
)
