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

    private val json = Json { ignoreUnknownKeys = true }
  }

  private val mutex = Mutex()

  /**
   * Initializes local SQLite database and runs first-install count verification ONCE.
   * On subsequent app launches, does NOT re-import or overwrite the database.
   */
  suspend fun ensureInitialized(forceRecheckOnly: Boolean = false): DatabaseInitResult = mutex.withLock {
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

      // First installation (or fallback if DB empty): ensure bundled questions exist in Room
      var bundledTotal = database.questionDao().getBundledTotalCount()
      if (bundledTotal == 0) {
        importBundledAssetJsonIntoRoom()
        bundledTotal = database.questionDao().getBundledTotalCount()
      }

      // Verify exact counts: Ear 437, Nose 382, Throat 615, Total 1434
      val countsMap = database.questionDao().getBundledCountsBySubject().associate { it.subjectName to it.count }
      val earCount = countsMap["Ear"] ?: 0
      val noseCount = countsMap["Nose"] ?: 0
      val throatCount = countsMap["Throat"] ?: 0

      if (earCount != EXPECTED_EAR ||
        noseCount != EXPECTED_NOSE ||
        throatCount != EXPECTED_THROAT ||
        bundledTotal != EXPECTED_TOTAL
      ) {
        return@withContext DatabaseInitResult.VerificationFailed(
          "Local ENT database count mismatch! Expected Ear=$EXPECTED_EAR, Nose=$EXPECTED_NOSE, " +
            "Throat=$EXPECTED_THROAT, Total=$EXPECTED_TOTAL; found Ear=$earCount, Nose=$noseCount, " +
            "Throat=$throatCount, Total=$bundledTotal."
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
          DatabaseMetadataEntity("storage_mode", "100% Local Room SQLite (No Network)"),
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
      DatabaseInitResult.Ready(
        earCount = earCount,
        noseCount = noseCount,
        throatCount = throatCount,
        totalBundledCount = bundledTotal,
        totalAllCount = totalAll,
        wasFirstInstallRun = !metaDone,
        verifiedAtMs = nowMs,
        dbFileSizeBytes = if (dbFile.exists()) dbFile.length() else 0L,
        dbFilePath = dbFile.absolutePath,
      )
    }
  }

  private suspend fun importBundledAssetJsonIntoRoom() {
    val rawText = context.assets.open(EntDatabase.BUNDLED_JSON_ASSET).bufferedReader().use { it.readText() }
    val items = json.decodeFromString<List<BundledQuestionJson>>(rawText)
    val nowMs = System.currentTimeMillis()
    val sortMap = mutableMapOf("Ear" to 0, "Nose" to 0, "Throat" to 0)

    val subjects = listOf(
      SubjectEntity("Ear", "Otology, Neurotology, Audiology, Tympanic Membrane, Mastoid & Facial Nerve (437 Verified MCQs)", 1, true, nowMs),
      SubjectEntity("Nose", "Rhinology, Paranasal Sinuses, Epistaxis, Trauma, Septum & Sinonasal Tumors (382 Verified MCQs)", 2, true, nowMs),
      SubjectEntity("Throat", "Laryngology, Pharynx, Tonsils, Oral Cavity, Salivary Glands, Esophagus & Neck (615 Verified MCQs)", 3, true, nowMs),
    )

    val qEntities = ArrayList<QuestionEntity>(items.size)
    val optEntities = ArrayList<QuestionOptionEntity>(items.size * 5)

    for (item in items) {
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
          sourceBank = "bundled",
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

    database.withTransaction {
      database.subjectDao().upsertSubjects(subjects)
      database.questionDao().insertQuestions(qEntities)
      database.questionDao().insertOptions(optEntities)
    }
  }
}
