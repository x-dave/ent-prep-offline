package com.entprep.offline.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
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
import com.entprep.offline.drm.AndroidKeystoreCryptoProvider
import com.entprep.offline.drm.DeviceCryptoProvider
import com.entprep.offline.drm.SealedBlob
import kotlinx.serialization.json.Json
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.SecureRandom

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
    const val ENCRYPTION_ENGINE = "SQLCipher AES-256 (Keystore-Sealed Key)"

    @Volatile private var instance: EntDatabase? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun getInstance(
      context: Context,
      cryptoProvider: DeviceCryptoProvider = AndroidKeystoreCryptoProvider(context.applicationContext),
    ): EntDatabase {
      return instance ?: synchronized(this) {
        instance ?: buildEncryptedDatabase(context.applicationContext, cryptoProvider).also {
          instance = it
        }
      }
    }

    private fun loadOrCreateDatabasePassphrase(
      appContext: Context,
      cryptoProvider: DeviceCryptoProvider,
    ): ByteArray {
      val drmDir = File(appContext.filesDir, "drm").apply { mkdirs() }
      val keyFile = File(drmDir, "sealed_db_key.json")
      return if (keyFile.exists()) {
        val blob = json.decodeFromString(SealedBlob.serializer(), keyFile.readText(Charsets.UTF_8))
        cryptoProvider.unsealSecretLocally(blob)
      } else {
        val rawKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val sealed = cryptoProvider.sealSecretLocally(rawKey)
        keyFile.writeText(json.encodeToString(SealedBlob.serializer(), sealed), Charsets.UTF_8)
        rawKey
      }
    }

    private fun buildEncryptedDatabase(
      appContext: Context,
      cryptoProvider: DeviceCryptoProvider,
    ): EntDatabase {
      System.loadLibrary("sqlcipher")
      val passphrase = loadOrCreateDatabasePassphrase(appContext, cryptoProvider)
      val cipherFactory = SupportOpenHelperFactory(passphrase)
      return Room.databaseBuilder(
        appContext,
        EntDatabase::class.java,
        DATABASE_NAME,
      )
        .openHelperFactory(cipherFactory)
        .addCallback(
          object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
              super.onOpen(db)
              db.execSQL("PRAGMA foreign_keys = ON;")
            }
          }
        )
        .build()
    }

    /**
     * Test-only Room builder allowing JVM Robolectric tests where Android native libsqlcipher.so
     * cannot execute on a Windows/Linux host JVM.
     */
    internal fun buildForTesting(
      context: Context,
      openHelperFactory: SupportSQLiteOpenHelper.Factory? = null,
      inMemory: Boolean = false,
    ): EntDatabase {
      synchronized(this) {
        instance?.close()
        val builder = if (inMemory) {
          Room.inMemoryDatabaseBuilder(context, EntDatabase::class.java).allowMainThreadQueries()
        } else {
          Room.databaseBuilder(context, EntDatabase::class.java, DATABASE_NAME)
            .allowMainThreadQueries()
        }
        if (openHelperFactory != null) {
          builder.openHelperFactory(openHelperFactory)
        }
        builder.addCallback(
          object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
              super.onOpen(db)
              db.execSQL("PRAGMA foreign_keys = ON;")
            }
          }
        )
        val built = builder.build()
        instance = built
        return built
      }
    }

    internal fun resetForTesting() {
      synchronized(this) {
        instance?.close()
        instance = null
      }
    }
  }
}
