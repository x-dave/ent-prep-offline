package com.entprep.offline

import android.content.Context
import android.content.pm.PackageManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import com.entprep.offline.data.local.DatabaseInitResult
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.SettingsRepository
import com.entprep.offline.data.local.ThemeMode
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.QuizConfig
import com.entprep.offline.data.repository.QuizMode
import com.entprep.offline.data.repository.parseCorrectIndices
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineDatabaseVerificationTest {
  private lateinit var context: Context
  private lateinit var database: EntDatabase
  private lateinit var dataStoreFile: File
  private lateinit var dataStore: DataStore<Preferences>
  private lateinit var settingsRepo: SettingsRepository
  private lateinit var repository: EntRepository

  private fun loadRepoDatasetJson(): String {
    val cwd = File(System.getProperty("user.dir") ?: ".")
    val candidates = listOf(
      File(cwd, "../dataset/ent_mcqs_verified.json"),
      File(cwd, "../../dataset/ent_mcqs_verified.json"),
      File(cwd, "dataset/ent_mcqs_verified.json"),
    )
    return candidates.first { it.exists() }.readText(Charsets.UTF_8)
  }

  private suspend fun seedLicensedDataset() {
    repository.initializer.importDecryptedMcqsIntoSqlCipher(
      rawJson = loadRepoDatasetJson(),
      entitledSubjects = listOf("Ear", "Nose", "Throat"),
    )
    repository.initializeDatabase()
  }

  @Before
  fun setup() {
    EntDatabase.resetForTesting()
    context = ApplicationProvider.getApplicationContext()
    database = EntDatabase.buildForTesting(context, openHelperFactory = null, inMemory = true)
    dataStoreFile = File(context.filesDir, "test_settings_${UUID.randomUUID()}.preferences_pb")
    dataStore = PreferenceDataStoreFactory.create(produceFile = { dataStoreFile })
    settingsRepo = SettingsRepository(dataStore)
    repository = EntRepository(context, database, settingsRepo)
  }

  @After
  fun tearDown() {
    EntDatabase.resetForTesting()
    dataStoreFile.delete()
  }

  @Test
  fun manifestContainsZeroNetworkPermissionsAndNoPlaintextBundledAssets() {
    @Suppress("DEPRECATION")
    val pkgInfo = context.packageManager.getPackageInfo(
      context.packageName,
      PackageManager.GET_PERMISSIONS,
    )
    val requested = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
    assertFalse("INTERNET must not be present", "android.permission.INTERNET" in requested)
    assertFalse("ACCESS_NETWORK_STATE must not be present", "android.permission.ACCESS_NETWORK_STATE" in requested)
    assertFalse("ACCESS_WIFI_STATE must not be present", "android.permission.ACCESS_WIFI_STATE" in requested)

    // Ensure plaintext bundled MCQ files were stripped from APK assets/
    val rootAssets = context.assets.list("")?.toSet() ?: emptySet()
    assertFalse("ent_mcqs_verified.json must not exist plaintext in APK assets", "ent_mcqs_verified.json" in rootAssets)
    val dbAssets = context.assets.list("databases")?.toSet() ?: emptySet()
    assertFalse("Plaintext ent_mcq_bank.db must not exist in APK assets", "ent_mcq_bank.db" in dbAssets)
  }

  @Test
  fun firstInstallInitializesAndVerifiesExact1434CountsOnce(): Unit = runBlocking {
    val firstInit = repository.initializer.importDecryptedMcqsIntoSqlCipher(
      rawJson = loadRepoDatasetJson(),
      entitledSubjects = listOf("Ear", "Nose", "Throat"),
    )
    assertTrue("Expected DatabaseInitResult.Ready, got $firstInit", firstInit is DatabaseInitResult.Ready)
    val ready = firstInit as DatabaseInitResult.Ready
    assertEquals(437, ready.earCount)
    assertEquals(382, ready.noseCount)
    assertEquals(615, ready.throatCount)
    assertEquals(1434, ready.totalBundledCount)
    assertEquals(1434, ready.totalAllCount)
    assertTrue("Expected first install verification run", ready.wasFirstInstallRun)

    // Verify normalized question_options rows also exist in SQLite (6,895 total options)
    val optCursor = database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM question_options")
    optCursor.use {
      assertTrue(it.moveToFirst())
      assertEquals(6895, it.getInt(0))
    }

    // Add local user state (bookmark + personal note)
    repository.updateBookmarkNote("EAR-001", "Preserved across launches")

    // Second launch: should skip re-import & preserve user state
    val secondInit = repository.initializeDatabase()
    assertTrue(secondInit is DatabaseInitResult.Ready)
    val secondReady = secondInit as DatabaseInitResult.Ready
    assertFalse("Second launch must NOT re-run initial import", secondReady.wasFirstInstallRun)
    assertEquals(1434, secondReady.totalBundledCount)

    val ear1 = repository.getQuestionWithState("EAR-001")
    assertNotNull(ear1?.bookmark)
    assertEquals("Preserved across launches", ear1?.bookmark?.note)
  }

  @Test
  fun browseSearchFiltersAndKeyCorrectionMetadataWorkOffline(): Unit = runBlocking {
    seedLicensedDataset()

    val allRows = repository.observeFilteredQuestions(
      subject = "ALL",
      chapter = "ALL",
      sourceTag = "ALL",
      bookmarkedOnly = false,
      incorrectOnly = false,
      keyCorrectedOnly = false,
      unattemptedOnly = false,
      searchQuery = "",
    ).first()
    assertEquals(1434, allRows.size)

    val keyCorrectedRows = repository.observeFilteredQuestions(
      subject = "ALL",
      chapter = "ALL",
      sourceTag = "ALL",
      bookmarkedOnly = false,
      incorrectOnly = false,
      keyCorrectedOnly = true,
      unattemptedOnly = false,
      searchQuery = "",
    ).first()
    assertEquals(114, keyCorrectedRows.size)

    val cholesteatomaEar = repository.observeFilteredQuestions(
      subject = "Ear",
      chapter = "ALL",
      sourceTag = "ALL",
      bookmarkedOnly = false,
      incorrectOnly = false,
      keyCorrectedOnly = false,
      unattemptedOnly = false,
      searchQuery = "cholesteatoma",
    ).first()
    assertTrue("Expected matches for 'cholesteatoma' in Ear", cholesteatomaEar.isNotEmpty())
    assertTrue(cholesteatomaEar.all { it.question.subjectName == "Ear" })

    // Verify multi-select item THROAT-197
    val throat197 = repository.getQuestionWithState("THROAT-197")
    assertNotNull(throat197)
    assertFalse(throat197!!.question.isSingleSelect)
    assertEquals(listOf(4, 5, 6), throat197.question.parseCorrectIndices())
  }

  @Test
  fun practiceTimedExamWrongBankAnalyticsAndStreaksPersistLocally(): Unit = runBlocking {
    seedLicensedDataset()

    // 1) Practice Quiz with 5 Ear MCQs: answer Q0 wrong, answer remaining 4 right
    val practiceId = repository.startQuizSession(
      QuizConfig(
        mode = QuizMode.PRACTICE,
        title = "Ear Practice Check",
        subjects = listOf("Ear"),
        questionCount = 5,
        randomizeOrder = false,
        shuffleOptions = true,
      )
    )
    val practiceAttempts = repository.observeSessionAttempts(practiceId).first()
    assertEquals(5, practiceAttempts.size)

    val firstAtt = practiceAttempts.first()
    val firstCorrect = firstAtt.questionWithState.question.parseCorrectIndices()
    val wrongPick = listOf((0..4).first { it !in firstCorrect })
    repository.recordAttemptSelection(
      sessionId = practiceId,
      attemptId = firstAtt.attempt.attemptId,
      selectedOriginalIndices = wrongPick,
      gradeImmediately = true,
    )
    for (att in practiceAttempts.drop(1)) {
      val corr = att.questionWithState.question.parseCorrectIndices()
      repository.recordAttemptSelection(
        sessionId = practiceId,
        attemptId = att.attempt.attemptId,
        selectedOriginalIndices = corr,
        gradeImmediately = true,
      )
    }
    repository.submitAndCompleteSession(practiceId, finalElapsedSeconds = 95)

    val completedPractice = repository.observeSession(practiceId).first()!!
    assertTrue(completedPractice.isCompleted)
    assertEquals(4, completedPractice.correctCount)
    assertEquals(80f, completedPractice.scorePercent, 0.1f)

    // Wrong question should now be tracked in Incorrect Bank
    val wrongBank = repository.observeIncorrectQuestions(includeResolved = false).first()
    assertEquals(1, wrongBank.size)
    assertEquals(firstAtt.questionWithState.question.id, wrongBank.first().question.id)

    // 2) Timed Exam with deferred grading until submit
    val examId = repository.startQuizSession(
      QuizConfig(
        mode = QuizMode.TIMED_EXAM,
        title = "Throat Timed Exam",
        subjects = listOf("Throat"),
        questionCount = 4,
        randomizeOrder = false,
        shuffleOptions = false,
        timeLimitSeconds = 300,
      )
    )
    val examAttempts = repository.observeSessionAttempts(examId).first()
    assertEquals(4, examAttempts.size)

    for (att in examAttempts) {
      val corr = att.questionWithState.question.parseCorrectIndices()
      repository.recordAttemptSelection(
        sessionId = examId,
        attemptId = att.attempt.attemptId,
        selectedOriginalIndices = corr,
        gradeImmediately = false,
      )
    }

    // Verify Timed Exam defers grading prior to submission
    val preSubmitAttempts = repository.observeSessionAttempts(examId).first()
    assertTrue(preSubmitAttempts.all { it.attempt.isCorrect == null })

    repository.submitAndCompleteSession(examId, finalElapsedSeconds = 110)
    val completedExam = repository.observeSession(examId).first()!!
    assertTrue(completedExam.isCompleted)
    assertEquals(4, completedExam.correctCount)
    assertEquals(100f, completedExam.scorePercent, 0.1f)

    val stats = repository.observeOverallStats().first()
    assertEquals(1434, stats.totalQuestions)
    assertEquals(9, stats.attemptedUnique)
    assertEquals(1, stats.completedPracticeCount)
    assertEquals(1, stats.completedExamCount)
    assertEquals(100f, stats.bestExamScore, 0.1f)

    val streak = repository.observeStreakSummary().first()
    assertTrue(streak.practicedToday)
    assertEquals(1, streak.currentStreakDays)
    assertEquals(9, streak.todayQuestionsCount)
  }

  @Test
  fun localBackupRestoreAndJsonBankImportPersistInRoom(): Unit = runBlocking {
    seedLicensedDataset()

    // Create user progress & settings
    repository.updateThemeMode(ThemeMode.DARK)
    repository.updateBookmarkNote("NOSE-001", "Remember Kiesselbach plexus")
    repository.recordQuickStudyCheck("EAR-002", listOf(9), isCorrect = false)

    // Import additional local JSON bank with a new subject + 2 new MCQs + 1 duplicate ID
    val customBankJson = """
      {
        "subject": "Pediatric ENT",
        "description": "Imported local expansion bank",
        "questions": [
          {
            "id": "PED-001",
            "subject": "Pediatric ENT",
            "chapter": "Airway Anomalies",
            "stem": "Most common congenital laryngeal anomaly causing stridor in newborns?",
            "options": ["Laryngomalacia", "Subglottic stenosis", "Vocal cord paralysis", "Laryngeal web"],
            "correct_indices": [0],
            "explanation": "Laryngomalacia accounts for 60-75% of congenital stridor cases."
          },
          {
            "id": "PED-002",
            "subject": "Pediatric ENT",
            "chapter": "Tonsils & Adenoids",
            "stem": "Absolute indication for pediatric tonsillectomy?",
            "options": ["Mild snoring", "Obstructive sleep apnea", "Single sore throat", "Allergic rhinitis"],
            "correct_indices": [1],
            "explanation": "Pediatric OSA due to adenotonsillar hypertrophy is a primary indication."
          },
          {
            "id": "EAR-001",
            "subject": "Ear",
            "chapter": "Duplicate Test",
            "stem": "Should be skipped because EAR-001 already exists",
            "options": ["A", "B", "C", "D"],
            "correct_indices": [0],
            "explanation": "Duplicate"
          }
        ]
      }
    """.trimIndent()

    val importSummary = repository.importJsonBankFromString(customBankJson, "pediatric_ent.json")
    assertEquals(2, importSummary.importedCount)
    assertEquals(1, importSummary.skippedDuplicates)
    assertEquals(listOf("Pediatric ENT"), importSummary.subjectsAdded)
    assertEquals(1436, importSummary.totalQuestionsNow)

    val diagnostics = repository.getStorageDiagnostics()
    assertEquals(437, diagnostics.earCount)
    assertEquals(382, diagnostics.noseCount)
    assertEquals(615, diagnostics.throatCount)
    assertEquals(1434, diagnostics.totalBundledCount)
    assertEquals(2, diagnostics.customImportedCount)
    assertEquals(1436, diagnostics.totalAllCount)

    // Export full local backup JSON
    val backupJson = repository.exportBackupJson()

    // Clear user tables & custom questions to simulate clean restore target
    database.backupRestoreDao().clearAttempts()
    database.backupRestoreDao().clearSessions()
    database.backupRestoreDao().clearIncorrect()
    database.backupRestoreDao().clearBookmarks()
    database.backupRestoreDao().clearDailyPractice()
    database.backupRestoreDao().clearCustomQuestions()
    database.backupRestoreDao().clearCustomSubjects()
    assertEquals(1434, database.questionDao().getTotalCount())
    assertEquals(0, repository.observeBookmarkedQuestions().first().size)

    // Restore from backup JSON
    val restoreSummary = repository.restoreBackupFromJson(backupJson)
    assertEquals(1, restoreSummary.customSubjectsRestored)
    assertEquals(2, restoreSummary.customQuestionsRestored)
    assertEquals(1, restoreSummary.bookmarksRestored)
    assertEquals(1, restoreSummary.incorrectRestored)
    assertEquals(1436, database.questionDao().getTotalCount())

    val restoredBookmark = repository.getQuestionWithState("NOSE-001")?.bookmark
    assertNotNull(restoredBookmark)
    assertEquals("Remember Kiesselbach plexus", restoredBookmark?.note)
    assertEquals(ThemeMode.DARK, repository.settingsFlow.first().themeMode)
  }

  @Test
  fun unactivatedDatabaseRemainsLockedUntilLicensed(): Unit = runBlocking {
    val init = repository.initializeDatabase()
    assertTrue("Expected AwaitingActivation before DRM activation, got $init", init is DatabaseInitResult.AwaitingActivation)
    assertEquals(0, database.questionDao().getTotalCount())
  }
}
