package com.entprep.offline.data.local

import android.content.Context
import androidx.room.withTransaction
import com.entprep.offline.data.local.entity.DatabaseMetadataEntity
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuestionOptionEntity
import com.entprep.offline.data.local.entity.SubjectEntity
import com.entprep.offline.data.local.model.BundledQuestionJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

sealed class DatabaseInitResult {
  data class Ready(
    val earCount: Int,
    val noseCount: Int,
    val throatCount: Int,
    val totalBundledCount: Int,
    val totalAllCount: Int,
    val wasFirstInstallRun: Boolean,
    val verifiedAtMs: Long,
    val dbFileSizeBytes: Long,
    val dbFilePath: String,
  ) : DatabaseInitResult()

  data class AwaitingActivation(val message: String) : DatabaseInitResult()

  data class VerificationFailed(val message: String) : DatabaseInitResult()
}

class DatabaseInitializer(
  private val context: Context,
  private val database: EntDatabase,
  private val settingsRepo: SettingsRepository,
) {
  companion object {
    const val EXPECTED_EAR = 437
    const val EXPECTED_NOSE = 382
    const val EXPECTED_THROAT = 615
    const val EXPECTED_TOTAL = 1434

    val SUBJECT_EXPECTED_COUNTS = mapOf(
      "Ear" to EXPECTED_EAR,
      "Nose" to EXPECTED_NOSE,
      "Throat" to EXPECTED_THROAT,
    )

    private val json = Json { ignoreUnknownKeys = true }
  }

  private val mutex = Mutex()

  /**
   * Verifies the locally encrypted SQLCipher database on launch without overwriting existing study data.
   * When locked/unactivated (0 bundled questions), returns AwaitingActivation until a signed license + pack
   * is decrypted into SQLCipher.
   */
  suspend fun ensureInitialized(
    forceRecheckOnly: Boolean = false,
    expectedSubjects: List<String>? = null,
  ): DatabaseInitResult = mutex.withLock {
    withContext(Dispatchers.IO) {
      val settings = settingsRepo.settingsFlow.first()
      val dbFile = context.getDatabasePath(EntDatabase.DATABASE_NAME)
      val metaDone = database.metadataDao().getValue("initial_import_completed") == "true"

      if (settings.firstInstallVerified && metaDone && !forceRecheckOnly) {
        val totalAll = database.questionDao().getTotalCount()
        return@withContext DatabaseInitResult.Ready(
          earCount = settings.verifiedEarCount,
          noseCount = settings.verifiedNoseCount,
          throatCount = settings.verifiedThroatCount,
          totalBundledCount = settings.verifiedTotalCount,
          totalAllCount = totalAll,
          wasFirstInstallRun = false,
          verifiedAtMs = settings.firstVerifiedAtMs,
          dbFileSizeBytes = if (dbFile.exists()) dbFile.length() else 0L,
          dbFilePath = dbFile.absolutePath,
        )
      }

      val bundledTotal = database.questionDao().getBundledTotalCount()
      if (bundledTotal == 0) {
        return@withContext DatabaseInitResult.AwaitingActivation(
          "No decrypted study pack found yet in SQLCipher database. Activate with your signed license & pack."
        )
      }

      verifyCountsAndMarkComplete(
        expectedSubjects = expectedSubjects,
        wasFirstRun = !metaDone,
      )
    }
  }

  /**
   * Imports AES-256-GCM decrypted verified MCQs directly into the local SQLCipher Room database
   * inside a single ACID transaction, then verifies subject counts match the license entitlement.
   */
  suspend fun importDecryptedMcqsIntoSqlCipher(
    rawJson: String,
    entitledSubjects: List<String>,
  ): DatabaseInitResult = mutex.withLock {
    withContext(Dispatchers.IO) {
      val items = json.decodeFromString<List<BundledQuestionJson>>(rawJson)
      val allowed = if (entitledSubjects.isEmpty() || "*" in entitledSubjects) {
        setOf("Ear", "Nose", "Throat")
      } else {
        entitledSubjects.toSet()
      }
      val filteredItems = items.filter { it.section in allowed }
      val nowMs = System.currentTimeMillis()
      val sortMap = mutableMapOf("Ear" to 0, "Nose" to 0, "Throat" to 0)

      val subjectMeta = listOf(
        SubjectEntity("Ear", "Otology, Neurotology, Audiology, Tympanic Membrane, Mastoid & Facial Nerve (437 Verified MCQs)", 1, true, nowMs),
        SubjectEntity("Nose", "Rhinology, Paranasal Sinuses, Epistaxis, Trauma, Septum & Sinonasal Tumors (382 Verified MCQs)", 2, true, nowMs),
        SubjectEntity("Throat", "Laryngology, Pharynx, Tonsils, Oral Cavity, Salivary Glands, Esophagus & Neck (615 Verified MCQs)", 3, true, nowMs),
      ).filter { it.name in allowed }

      val qEntities = ArrayList<QuestionEntity>(filteredItems.size)
      val optEntities = ArrayList<QuestionOptionEntity>(filteredItems.size * 5)

      for (item in filteredItems) {
        val nextIdx = (sortMap[item.section] ?: 0) + 1
        sortMap[item.section] = nextIdx
        val correctSet = item.correctIndices.toSet()

        qEntities.add(
          QuestionEntity(
            id = item.id,
            subjectName = item.section,
            chapterName = item.chapter,
            origNum = item.origNum,
            page = item.page,
            title = item.title,
            stem = item.stem,
            optionsJson = json.encodeToString(item.options),
            correctIndicesJson = json.encodeToString(item.correctIndices),
            pdfStarredIndicesJson = json.encodeToString(item.pdfStarredIndices),
            keyCorrected = item.keyCorrected,
            isSingleSelect = item.single,
            shuffleAnswers = item.shuffleanswers,
            explanation = item.explanation,
            generalFeedbackHtml = item.generalFeedbackHtml,
            sourceTagsJson = json.encodeToString(item.sourceTags),
            tagsJson = json.encodeToString(item.tags),
            sourceBank = "licensed_pack",
            isBundled = true,
            sortIndex = nextIdx,
            createdAt = nowMs,
          )
        )

        item.options.forEachIndexed { idx, optText ->
          optEntities.add(
            QuestionOptionEntity(
              questionId = item.id,
              optionIndex = idx,
              optionText = optText,
              isCorrect = idx in correctSet,
            )
          )
        }
      }

      val alreadyDone = database.metadataDao().getValue("initial_import_completed") == "true"
      database.withTransaction {
        // Insert new licensed subjects & questions safely (IGNORE preserves bookmarks/progress on re-activation)
        database.subjectDao().upsertSubjects(subjectMeta)
        database.questionDao().insertQuestions(qEntities)
        database.questionDao().insertOptions(optEntities)
      }

      verifyCountsAndMarkComplete(
        expectedSubjects = allowed.toList(),
        wasFirstRun = !alreadyDone,
      )
    }
  }

  private suspend fun verifyCountsAndMarkComplete(
    expectedSubjects: List<String>?,
    wasFirstRun: Boolean,
  ): DatabaseInitResult {
    val dbFile = context.getDatabasePath(EntDatabase.DATABASE_NAME)
    val countsMap = database.questionDao().getBundledCountsBySubject().associate { it.subjectName to it.count }
    val earCount = countsMap["Ear"] ?: 0
    val noseCount = countsMap["Nose"] ?: 0
    val throatCount = countsMap["Throat"] ?: 0
    val bundledTotal = database.questionDao().getBundledTotalCount()

    val requiredSubjects = if (expectedSubjects.isNullOrEmpty() || "*" in expectedSubjects) {
      setOf("Ear", "Nose", "Throat")
    } else {
      expectedSubjects.toSet()
    }

    val expectedEar = if ("Ear" in requiredSubjects) EXPECTED_EAR else 0
    val expectedNose = if ("Nose" in requiredSubjects) EXPECTED_NOSE else 0
    val expectedThroat = if ("Throat" in requiredSubjects) EXPECTED_THROAT else 0

    val mismatch = ("Ear" in requiredSubjects && earCount != EXPECTED_EAR) ||
      ("Nose" in requiredSubjects && noseCount != EXPECTED_NOSE) ||
      ("Throat" in requiredSubjects && throatCount != EXPECTED_THROAT)

    if (mismatch) {
      return DatabaseInitResult.VerificationFailed(
        "Encrypted SQLCipher count mismatch! Expected Ear=$expectedEar, Nose=$expectedNose, " +
          "Throat=$expectedThroat; found Ear=$earCount, Nose=$noseCount, Throat=$throatCount."
      )
    }

    val nowMs = System.currentTimeMillis()
    database.metadataDao().upsert(
      listOf(
        DatabaseMetadataEntity("initial_import_completed", "true"),
        DatabaseMetadataEntity("ear_count", earCount.toString()),
        DatabaseMetadataEntity("nose_count", noseCount.toString()),
        DatabaseMetadataEntity("throat_count", throatCount.toString()),
        DatabaseMetadataEntity("total_bundled_count", bundledTotal.toString()),
        DatabaseMetadataEntity("verified_at_epoch_ms", nowMs.toString()),
        DatabaseMetadataEntity("storage_mode", "SQLCipher + AES-256-GCM Offline DRM"),
      )
    )

    settingsRepo.markFirstInstallVerified(
      earCount = earCount,
      noseCount = noseCount,
      throatCount = throatCount,
      totalCount = bundledTotal,
      verifiedAtMs = nowMs,
    )

    val totalAll = database.questionDao().getTotalCount()
    return DatabaseInitResult.Ready(
      earCount = earCount,
      noseCount = noseCount,
      throatCount = throatCount,
      totalBundledCount = bundledTotal,
      totalAllCount = totalAll,
      wasFirstInstallRun = wasFirstRun,
      verifiedAtMs = nowMs,
      dbFileSizeBytes = if (dbFile.exists()) dbFile.length() else 0L,
      dbFilePath = dbFile.absolutePath,
    )
  }
}
