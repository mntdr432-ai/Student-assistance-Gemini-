package com.example.data

import com.example.data.local.AudioChunkDao
import com.example.data.local.AudioChunkEntity
import com.example.data.local.LectureDao
import com.example.data.local.LectureEntity
import com.example.data.local.QuestionAnswerDao
import com.example.data.local.QuestionAnswerEntity
import com.example.data.local.StudyDocumentDao
import com.example.data.local.StudyDocumentEntity
import com.example.data.local.StudyPageEntity
import kotlinx.coroutines.flow.Flow

class LectureRepository(
    private val lectureDao: LectureDao,
    private val chunkDao: AudioChunkDao,
    private val qaDao: QuestionAnswerDao,
    private val docDao: StudyDocumentDao,
) {
    val allLectures: Flow<List<LectureEntity>> = lectureDao.observeAllLectures()
    val allDocuments: Flow<List<StudyDocumentEntity>> = docDao.observeAllDocuments()
    val activeQueueCount: Flow<Int> = chunkDao.observeActiveQueueCount()
    val totalFailedCount: Flow<Int> = chunkDao.observeFailedCount()
    val documentCount: Flow<Int> = docDao.observeDocumentCount()
    val indexedPageCount: Flow<Int> = docDao.observePageCount()

    fun observeLecture(id: Long): Flow<LectureEntity?> = lectureDao.observeLectureById(id)
    fun observeChunks(lectureId: Long): Flow<List<AudioChunkEntity>> = chunkDao.observeChunksForLecture(lectureId)
    fun observeQAs(lectureId: Long): Flow<List<QuestionAnswerEntity>> = qaDao.observeForLecture(lectureId)

    suspend fun getLecture(id: Long): LectureEntity? = lectureDao.getLectureById(id)
    suspend fun getLatestLecture(): LectureEntity? = lectureDao.getLatestLecture()
    suspend fun createLecture(lecture: LectureEntity): Long = lectureDao.insertLecture(lecture)
    suspend fun updateLectureState(id: Long, status: String, durationMs: Long, endedAt: Long? = null) =
        lectureDao.updateLectureState(id, status, durationMs, endedAt)
    suspend fun updateLectureTranscript(id: Long, transcript: String) =
        lectureDao.updateTranscript(id, transcript)
    suspend fun updateLectureDetails(id: Long, title: String, subject: String, transcript: String) =
        lectureDao.updateLectureDetails(id, title, subject, transcript)
    suspend fun updateExportedDocxUri(id: Long, uri: String) =
        lectureDao.updateExportedDocxUri(id, uri)
    suspend fun deleteLecture(id: Long) = lectureDao.deleteLectureById(id)

    suspend fun addChunk(chunk: AudioChunkEntity): Long {
        val id = chunkDao.insertChunk(chunk)
        lectureDao.refreshChunkStats(chunk.lectureId)
        return id
    }

    suspend fun getChunks(lectureId: Long): List<AudioChunkEntity> = chunkDao.getChunksForLecture(lectureId)
    suspend fun getNextPendingChunk(): AudioChunkEntity? = chunkDao.getNextPendingChunk()
    suspend fun resetStuckProcessingChunks() = chunkDao.resetStuckProcessingChunks()

    suspend fun updateChunkStatus(chunkId: Long, lectureId: Long, status: String, error: String? = null) {
        chunkDao.updateChunkStatus(chunkId, status, error)
        lectureDao.refreshChunkStats(lectureId)
    }

    suspend fun markChunkDone(chunkId: Long, lectureId: Long, text: String) {
        chunkDao.markChunkDone(chunkId, text)
        lectureDao.refreshChunkStats(lectureId)
    }

    suspend fun markChunkFailed(chunkId: Long, lectureId: Long, error: String) {
        chunkDao.markChunkFailed(chunkId, error)
        lectureDao.refreshChunkStats(lectureId)
    }

    suspend fun retryFailedChunksForLecture(lectureId: Long) {
        chunkDao.resetFailedChunksForLecture(lectureId)
        lectureDao.refreshChunkStats(lectureId)
    }

    suspend fun retrySingleChunk(chunkId: Long, lectureId: Long) {
        chunkDao.resetChunkToPending(chunkId)
        lectureDao.refreshChunkStats(lectureId)
    }

    suspend fun getQAsForLecture(lectureId: Long): List<QuestionAnswerEntity> = qaDao.getForLecture(lectureId)
    suspend fun getAllQAsForDedup(lectureId: Long): List<QuestionAnswerEntity> = qaDao.getAllForDeduplication(lectureId)
    suspend fun insertQA(item: QuestionAnswerEntity): Long = qaDao.insert(item)
    suspend fun updateQA(item: QuestionAnswerEntity) = qaDao.update(item)
    suspend fun deleteQA(id: Long) = qaDao.deleteById(id)

    suspend fun addStudyDocumentWithPages(doc: StudyDocumentEntity, pages: List<StudyPageEntity>): Long {
        val docId = docDao.insertDocument(doc)
        docDao.insertPages(pages.map { it.copy(documentId = docId) })
        return docId
    }

    suspend fun getAllStudyPages(): List<StudyPageEntity> = docDao.getAllPages()
    suspend fun getAllStudyDocuments(): List<StudyDocumentEntity> = docDao.getAllDocuments()
    suspend fun deleteStudyDocument(id: Long) = docDao.deleteDocumentById(id)
}
