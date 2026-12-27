package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LectureDao {
    @Query("SELECT * FROM lectures ORDER BY startedAt DESC")
    fun observeAllLectures(): Flow<List<LectureEntity>>

    @Query("SELECT * FROM lectures WHERE id = :id LIMIT 1")
    fun observeLectureById(id: Long): Flow<LectureEntity?>

    @Query("SELECT * FROM lectures WHERE id = :id LIMIT 1")
    suspend fun getLectureById(id: Long): LectureEntity?

    @Query("SELECT * FROM lectures ORDER BY startedAt DESC LIMIT 1")
    suspend fun getLatestLecture(): LectureEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLecture(lecture: LectureEntity): Long

    @Update
    suspend fun updateLecture(lecture: LectureEntity)

    @Query("UPDATE lectures SET status = :status, durationMs = :durationMs, endedAt = :endedAt WHERE id = :id")
    suspend fun updateLectureState(id: Long, status: String, durationMs: Long, endedAt: Long?)

    @Query("UPDATE lectures SET fullTranscript = :transcript WHERE id = :id")
    suspend fun updateTranscript(id: Long, transcript: String)

    @Query("UPDATE lectures SET title = :title, subject = :subject, fullTranscript = :transcript WHERE id = :id")
    suspend fun updateLectureDetails(id: Long, title: String, subject: String, transcript: String)

    @Query("UPDATE lectures SET exportedDocxUri = :uri WHERE id = :id")
    suspend fun updateExportedDocxUri(id: Long, uri: String)

    @Query(
        """
        UPDATE lectures SET
            chunkCount = (SELECT COUNT(*) FROM audio_chunks WHERE lectureId = :lectureId),
            processedChunkCount = (SELECT COUNT(*) FROM audio_chunks WHERE lectureId = :lectureId AND status = 'DONE'),
            failedChunkCount = (SELECT COUNT(*) FROM audio_chunks WHERE lectureId = :lectureId AND status = 'FAILED')
        WHERE id = :lectureId
        """
    )
    suspend fun refreshChunkStats(lectureId: Long)

    @Query("DELETE FROM lectures WHERE id = :id")
    suspend fun deleteLectureById(id: Long)
}

@Dao
interface AudioChunkDao {
    @Query("SELECT * FROM audio_chunks WHERE lectureId = :lectureId ORDER BY sequenceIndex ASC")
    fun observeChunksForLecture(lectureId: Long): Flow<List<AudioChunkEntity>>

    @Query("SELECT * FROM audio_chunks WHERE lectureId = :lectureId ORDER BY sequenceIndex ASC")
    suspend fun getChunksForLecture(lectureId: Long): List<AudioChunkEntity>

    @Query("SELECT * FROM audio_chunks WHERE status = 'PENDING' ORDER BY lectureId ASC, sequenceIndex ASC LIMIT 1")
    suspend fun getNextPendingChunk(): AudioChunkEntity?

    @Query("SELECT * FROM audio_chunks WHERE status = 'FAILED' AND lectureId = :lectureId ORDER BY sequenceIndex ASC")
    suspend fun getFailedChunksForLecture(lectureId: Long): List<AudioChunkEntity>

    @Query("SELECT COUNT(*) FROM audio_chunks WHERE status = 'PENDING' OR status = 'PROCESSING'")
    fun observeActiveQueueCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM audio_chunks WHERE status = 'FAILED'")
    fun observeFailedCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunk(chunk: AudioChunkEntity): Long

    @Query("UPDATE audio_chunks SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateChunkStatus(id: Long, status: String, errorMessage: String?)

    @Query("UPDATE audio_chunks SET status = 'DONE', transcriptText = :text, errorMessage = NULL WHERE id = :id")
    suspend fun markChunkDone(id: Long, text: String)

    @Query("UPDATE audio_chunks SET status = 'FAILED', errorMessage = :error, retryCount = retryCount + 1 WHERE id = :id")
    suspend fun markChunkFailed(id: Long, error: String)

    @Query("UPDATE audio_chunks SET status = 'PENDING', errorMessage = NULL WHERE lectureId = :lectureId AND status = 'FAILED'")
    suspend fun resetFailedChunksForLecture(lectureId: Long)

    @Query("UPDATE audio_chunks SET status = 'PENDING', errorMessage = NULL WHERE id = :chunkId")
    suspend fun resetChunkToPending(chunkId: Long)

    @Query("UPDATE audio_chunks SET status = 'PENDING' WHERE status = 'PROCESSING'")
    suspend fun resetStuckProcessingChunks()
}

@Dao
interface QuestionAnswerDao {
    @Query("SELECT * FROM question_answers WHERE lectureId = :lectureId ORDER BY createdAt DESC")
    fun observeForLecture(lectureId: Long): Flow<List<QuestionAnswerEntity>>

    @Query("SELECT * FROM question_answers WHERE lectureId = :lectureId ORDER BY createdAt ASC")
    suspend fun getForLecture(lectureId: Long): List<QuestionAnswerEntity>

    @Query("SELECT * FROM question_answers WHERE lectureId = :lectureId")
    suspend fun getAllForDeduplication(lectureId: Long): List<QuestionAnswerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: QuestionAnswerEntity): Long

    @Update
    suspend fun update(item: QuestionAnswerEntity)

    @Query("DELETE FROM question_answers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface StudyDocumentDao {
    @Query("SELECT * FROM study_documents ORDER BY indexedAt DESC")
    fun observeAllDocuments(): Flow<List<StudyDocumentEntity>>

    @Query("SELECT * FROM study_documents ORDER BY indexedAt DESC")
    suspend fun getAllDocuments(): List<StudyDocumentEntity>

    @Query("SELECT COUNT(*) FROM study_documents")
    fun observeDocumentCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM study_pages")
    fun observePageCount(): Flow<Int>

    @Query("SELECT * FROM study_pages ORDER BY documentId ASC, pageNumber ASC")
    suspend fun getAllPages(): List<StudyPageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: StudyDocumentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<StudyPageEntity>)

    @Query("DELETE FROM study_documents WHERE id = :id")
    suspend fun deleteDocumentById(id: Long)
}
