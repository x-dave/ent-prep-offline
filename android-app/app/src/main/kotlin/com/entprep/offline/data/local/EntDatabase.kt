package com.entprep.offline.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.entprep.offline.data.local.dao.AnalyticsDao
import com.entprep.offline.data.local.dao.BackupRestoreDao
import com.entprep.offline.data.local.dao.MetadataDao
import com.entprep.offline.data.local.dao.QuestionDao
import com.entprep.offline.data.local.dao.QuizDao
import com.entprep.offline.data.local.dao.StudyProgressDao
import com.entprep.offline.data.local.dao.SubjectDao
import com.entprep.offline.data.local.entity.BookmarkEntity
import com.entprep.offline.data.local.entity.DailyPracticeEntity
import com.entprep.offline.data.local.entity.DatabaseMetadataEntity
import com.entprep.offline.data.local.entity.IncorrectQuestionEntity
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuestionOptionEntity
import com.entprep.offline.data.local.entity.QuizAttemptEntity
import com.entprep.offline.data.local.entity.QuizSessionEntity
import com.entprep.offline.data.local.entity.SubjectEntity

@Database(
  entities = [
    SubjectEntity::class,
    QuestionEntity::class,
    QuestionOptionEntity::class,
    BookmarkEntity::class,
    IncorrectQuestionEntity::class,
    QuizSessionEntity::class,
    QuizAttemptEntity::class,
    DailyPracticeEntity::class,
    DatabaseMetadataEntity::class,
  ],
  version = 1,
  exportSchema = true,
)
abstract class EntDatabase : RoomDatabase() {
  abstract fun subjectDao(): SubjectDao
  abstract fun questionDao(): QuestionDao
  abstract fun studyProgressDao(): StudyProgressDao
  abstract fun quizDao(): QuizDao
  abstract fun analyticsDao(): AnalyticsDao
  abstract fun metadataDao(): MetadataDao
  abstract fun backupRestoreDao(): BackupRestoreDao

  companion object {
    const val DATABASE_NAME = "ent_mcq_bank.db"
    const val ASSET_DATABASE_PATH = "databases/ent_mcq_bank.db"
    const val BUNDLED_JSON_ASSET = "ent_mcqs_verified.json"

    @Volatile private var instance: EntDatabase? = null

    fun getInstance(context: Context): EntDatabase {
      return instance ?: synchronized(this) {
        instance ?: buildDatabase(context.applicationContext).also { instance = it }
      }
    }

    private fun buildDatabase(appContext: Context): EntDatabase {
      val builder = Room.databaseBuilder(
        appContext,
        EntDatabase::class.java,
        DATABASE_NAME,
      )
      // Bundle pre-populated SQLite DB asset if present in APK assets
      val hasPrepopulatedAsset = runCatching {
        appContext.assets.open(ASSET_DATABASE_PATH).use { true }
      }.getOrDefault(false)

      if (hasPrepopulatedAsset) {
        builder.createFromAsset(ASSET_DATABASE_PATH)
      }

      builder.addCallback(
        object : Callback() {
          override fun onOpen(db: SupportSQLiteDatabase) {
            super.onOpen(db)
            db.execSQL("PRAGMA foreign_keys = ON;")
          }
        }
      )

      return builder.build()
    }

    internal fun resetForTesting() {
      synchronized(this) {
        instance?.close()
        instance = null
      }
    }
  }
}
