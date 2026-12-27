package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LectureEntity::class,
        AudioChunkEntity::class,
        QuestionAnswerEntity::class,
        StudyDocumentEntity::class,
        StudyPageEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class LectureDatabase : RoomDatabase() {
    abstract fun lectureDao(): LectureDao
    abstract fun audioChunkDao(): AudioChunkDao
    abstract fun questionAnswerDao(): QuestionAnswerDao
    abstract fun studyDocumentDao(): StudyDocumentDao

    companion object {
        @Volatile
        private var INSTANCE: LectureDatabase? = null

        fun getInstance(context: Context): LectureDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LectureDatabase::class.java,
                    "lecture_ai.db",
                ).fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
