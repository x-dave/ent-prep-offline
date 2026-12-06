package com.entprep.offline.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.entprep.offline.data.backup.BackupManager
import com.entprep.offline.data.backup.RestoreSummary
import com.entprep.offline.data.importer.ImportBankSummary
import com.entprep.offline.data.importer.JsonBankImporter
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.data.local.DatabaseInitResult
import com.entprep.offline.data.local.DatabaseInitializer
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.SettingsRepository
import com.entprep.offline.drm.DrmGateState
import com.entprep.offline.drm.DrmManager
import com.entprep.offline.data.local.entity.BookmarkEntity
import com.entprep.offline.data.local.entity.DailyPracticeEntity
import com.entprep.offline.data.local.entity.DatabaseMetadataEntity
import com.entprep.offline.data.local.entity.IncorrectQuestionEntity
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuizAttemptEntity
import com.entprep.offline.data.local.entity.QuizSessionEntity
import com.entprep.offline.data.local.model.AttemptWithQuestion
import com.entprep.offline.data.local.model.ChapterAnalyticsRow
import com.entprep.offline.data.local.model.ChapterCountRow
import com.entprep.offline.data.local.model.OverallStatsRow
import com.entprep.offline.data.local.model.QuestionBrowseRow
import com.entprep.offline.data.local.model.QuestionWithState
import com.entprep.offline.data.local.model.SubjectAnalyticsRow
import com.entprep.offline.data.local.model.SubjectSummaryRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class QuizMode(val dbValue: String, val label: String) {
  PRACTICE("PRACTICE", "Practice Quiz"),
  TIMED_EXAM("TIMED_EXAM", "Timed Exam"),
  INCORRECT_REVIEW("INCORRECT_REVIEW", "Incorrect Review"),
  BOOKMARK_REVIEW("BOOKMARK_REVIEW", "Bookmarks Review"),
}

data class QuizConfig(
  val mode: QuizMode,
  val title: String,
  val subjects: List<String> = emptyList(), // empty = all subjects
  val chapter: String = "ALL",
  val sourceTag: String = "ALL",
  val filterMode: String = "ALL", // ALL, UNATTEMPTED, BOOKMARKED, INCORRECT, KEY_CORRECTED
  val questionCount: Int = 25,
  val randomizeOrder: Boolean = true,
  val shuffleOptions: Boolean = true,
  val timeLimitSeconds: Int? = null,
)

data class StreakSummary(
  val currentStreakDays: Int = 0,
  val longestStreakDays: Int = 0,
  val practicedToday: Boolean = false,
  val todayQuestionsCount: Int = 0,
  val todayCorrectCount: Int = 0,
  val totalActiveDays: Int = 0,
)

data class StorageDiagnostics(
  val databaseFilePath: String,
  val databaseSizeBytes: Long,
  val earCount: Int,
  val noseCount: Int,
  val throatCount: Int,
  val totalBundledCount: Int,
  val totalAllCount: Int,
  val customImportedCount: Int,
  val metadataEntries: List<DatabaseMetadataEntity>,
)

class EntRepository(
  private val context: Context,
  val database: EntDatabase,
  val settingsRepo: SettingsRepository,
) {
  private val json = Json { ignoreUnknownKeys = true }
  val initializer = DatabaseInitializer(context, database, settingsRepo)
  val drmManager = DrmManager(context, database, initializer, settingsRepo)
  private val backupManager = BackupManager(context, database, settingsRepo)
  private val importer = JsonBankImporter(context, database)

  private val _initResult = MutableStateFlow<DatabaseInitResult?>(null)
  val initResult: StateFlow<DatabaseInitResult?> = _initResult.asStateFlow()

  val settingsFlow: Flow<AppSettings> = settingsRepo.settingsFlow

  suspend fun initializeDatabase(
    forceRecheckOnly: Boolean = false,
    expectedSubjects: List<String>? = null,
  ): DatabaseInitResult {
    val activeSubjects = expectedSubjects
      ?: (drmManager.gateState.value as? DrmGateState.Activated)?.license?.purchasedSubjects
    val result = initializer.ensureInitialized(forceRecheckOnly, activeSubjects)
    _initResult.value = result
    return result
  }

  // --- Subjects & Chapters ---
  fun observeSubjectsWithStats(): Flow<List<SubjectSummaryRow>> =
    database.subjectDao().observeSubjectsWithStats()

  fun observeChaptersWithCounts(subjectName: String): Flow<List<ChapterCountRow>> =
    database.questionDao().observeChaptersWithCounts(subjectName)

  suspend fun getAllSourceTags(): List<String> = withContext(Dispatchers.IO) {
    val rawList = database.questionDao().getDistinctSourceTagsJson()
    rawList.flatMap { raw ->
      runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }.distinct().sorted()
  }

  // --- Browse / Search / Filter ---
  fun observeFilteredQuestions(
    subject: String,
    chapter: String,
    sourceTag: String,
    bookmarkedOnly: Boolean,
    incorrectOnly: Boolean,
    keyCorrectedOnly: Boolean,
    unattemptedOnly: Boolean,
    searchQuery: String,
  ): Flow<List<QuestionBrowseRow>> = database.questionDao().observeFilteredQuestions(
    subject = subject,
    chapter = chapter,
    sourceTag = sourceTag,
    bookmarkedOnly = bookmarkedOnly,
    incorrectOnly = incorrectOnly,
    keyCorrectedOnly = keyCorrectedOnly,
    unattemptedOnly = unattemptedOnly,
    searchQuery = searchQuery.trim(),
  )

  fun observeQuestionWithState(questionId: String): Flow<QuestionWithState?> =
    database.questionDao().observeQuestionWithState(questionId)

  suspend fun getQuestionWithState(questionId: String): QuestionWithState? =
    database.questionDao().getQuestionWithState(questionId)

  // --- Bookmarks & Incorrect Bank ---
  fun observeBookmarkedQuestions(): Flow<List<QuestionWithState>> =
    database.studyProgressDao().observeBookmarkedQuestions()

  fun observeIncorrectQuestions(includeResolved: Boolean): Flow<List<QuestionWithState>> =
    database.studyProgressDao().observeIncorrectQuestions(includeResolved)

  suspend fun toggleBookmark(questionId: String): Boolean = withContext(Dispatchers.IO) {
    val existing = database.studyProgressDao().getBookmark(questionId)
    if (existing != null) {
      database.studyProgressDao().deleteBookmark(questionId)
      false
    } else {
      database.studyProgressDao().upsertBookmark(
        BookmarkEntity(questionId = questionId, note = "", createdAt = System.currentTimeMillis())
      )
      true
    }
  }

  suspend fun updateBookmarkNote(questionId: String, note: String) = withContext(Dispatchers.IO) {
    val existing = database.studyProgressDao().getBookmark(questionId)
    if (existing != null) {
      database.studyProgressDao().updateBookmarkNote(questionId, note.trim())
    } else {
      database.studyProgressDao().upsertBookmark(
        BookmarkEntity(questionId = questionId, note = note.trim(), createdAt = System.currentTimeMillis())
      )
    }
  }

  suspend fun setIncorrectResolved(questionId: String, resolved: Boolean) = withContext(Dispatchers.IO) {
    database.studyProgressDao().setIncorrectResolved(questionId, resolved)
  }

  // --- Quiz & Timed Exam Engine ---
  suspend fun startQuizSession(config: QuizConfig): String = withContext(Dispatchers.IO) {
    val useSubjectList = config.subjects.isNotEmpty()
    val subjectList = if (useSubjectList) config.subjects else listOf("")
    val candidates = database.questionDao().getCandidateQuestionIds(
      useSubjectList = useSubjectList,
      subjects = subjectList,
      chapter = config.chapter,
      sourceTag = config.sourceTag,
      filterMode = config.filterMode,
    )
    require(candidates.isNotEmpty()) { "No questions match the selected filters." }

    val orderedIds = if (config.randomizeOrder) candidates.shuffled() else candidates
    val selectedIds = if (config.questionCount > 0 && config.questionCount < orderedIds.size) {
      orderedIds.take(config.questionCount)
    } else {
      orderedIds
    }

    val sessionId = UUID.randomUUID().toString()
    val nowMs = System.currentTimeMillis()
    val subjectSummary = if (config.subjects.isEmpty()) "All Subjects" else config.subjects.joinToString(", ")

    val session = QuizSessionEntity(
      sessionId = sessionId,
      mode = config.mode.dbValue,
      title = config.title,
      subjectFilter = subjectSummary,
      chapterFilter = config.chapter,
      totalQuestions = selectedIds.size,
      answeredCount = 0,
      correctCount = 0,
      scorePercent = 0f,
      timeLimitSeconds = config.timeLimitSeconds,
      elapsedSeconds = 0,
      isCompleted = false,
      startedAt = nowMs,
      completedAt = null,
    )

    val attempts = selectedIds.mapIndexed { orderIdx, qId ->
      val qState = database.questionDao().getQuestionWithState(qId)
      val optCount = qState?.optionEntities?.size ?: decodeStringList(qState?.question?.optionsJson ?: "[]").size
      val naturalOrder = (0 until optCount).toList()
      val displayedOrder = if (config.shuffleOptions && qState?.question?.shuffleAnswers == true && optCount > 1) {
        naturalOrder.shuffled()
      } else {
        naturalOrder
      }
      QuizAttemptEntity(
        sessionId = sessionId,
        questionId = qId,
        questionOrder = orderIdx,
        selectedIndicesJson = "[]",
        displayedOrderJson = json.encodeToString(displayedOrder),
        isCorrect = null,
        isFlagged = false,
        timeSpentSeconds = 0,
        answeredAt = null,
      )
    }

    database.withTransaction {
      database.quizDao().insertSession(session)
      database.quizDao().insertAttempts(attempts)
    }

    sessionId
  }

  fun observeSession(sessionId: String): Flow<QuizSessionEntity?> =
    database.quizDao().observeSessionById(sessionId)

  fun observeSessionAttempts(sessionId: String): Flow<List<AttemptWithQuestion>> =
    database.quizDao().observeAttemptsWithQuestions(sessionId)

  fun observeRecentSessions(limit: Int = 50): Flow<List<QuizSessionEntity>> =
    database.quizDao().observeRecentSessions(limit)

  fun observeIncompleteSessions(): Flow<List<QuizSessionEntity>> =
    database.quizDao().observeIncompleteSessions()

  /**
   * Saves selection in Timed Exam (deferring grading until submission) OR grades immediately in Practice modes.
   */
  suspend fun recordAttemptSelection(
    sessionId: String,
    attemptId: Long,
    selectedOriginalIndices: List<Int>,
    gradeImmediately: Boolean,
  ) = withContext(Dispatchers.IO) {
    val sortedSel = selectedOriginalIndices.distinct().sorted()
    val selJson = json.encodeToString(sortedSel)
    val nowMs = System.currentTimeMillis()
    val todayIso = LocalDate.now().toString()

    database.withTransaction {
      val attempts = database.quizDao().getAttemptsForSession(sessionId)
      val target = attempts.firstOrNull { it.attemptId == attemptId } ?: return@withTransaction
      val qWithState = database.questionDao().getQuestionWithState(target.questionId) ?: return@withTransaction

      val wasAlreadyGraded = target.isCorrect != null
      val evaluatedCorrect: Boolean? = if (gradeImmediately) {
        val expected = decodeIntList(qWithState.question.correctIndicesJson).sorted()
        sortedSel.isNotEmpty() && sortedSel == expected
      } else {
        null
      }

      val updatedAttempt = target.copy(
        selectedIndicesJson = selJson,
        isCorrect = evaluatedCorrect,
        answeredAt = if (sortedSel.isNotEmpty()) nowMs else null,
      )
      database.quizDao().updateAttempt(updatedAttempt)

      // Update session answered/correct counters
      val refreshed = database.quizDao().getAttemptsForSession(sessionId)
      val answeredCount = refreshed.count { decodeIntList(it.selectedIndicesJson).isNotEmpty() }
      val correctCount = refreshed.count { it.isCorrect == true }
      val session = database.quizDao().getSessionById(sessionId)
      if (session != null) {
        val pct = if (session.totalQuestions > 0) (correctCount * 100f) / session.totalQuestions else 0f
        database.quizDao().updateSession(
          session.copy(
            answeredCount = answeredCount,
            correctCount = correctCount,
            scorePercent = pct,
          )
        )
      }

      // If graded immediately for the first time, update wrong bank & daily activity
      if (gradeImmediately && evaluatedCorrect != null && !wasAlreadyGraded) {
        updateIncorrectAndDaily(
          questionId = target.questionId,
          selectedJson = selJson,
          isCorrect = evaluatedCorrect,
          todayIso = todayIso,
          nowMs = nowMs,
        )
      }
    }
  }

  suspend fun toggleAttemptFlag(sessionId: String, attemptId: Long) = withContext(Dispatchers.IO) {
    val attempts = database.quizDao().getAttemptsForSession(sessionId)
    val target = attempts.firstOrNull { it.attemptId == attemptId } ?: return@withContext
    database.quizDao().updateAttempt(target.copy(isFlagged = !target.isFlagged))
  }

  suspend fun updateSessionElapsed(sessionId: String, elapsedSeconds: Int) = withContext(Dispatchers.IO) {
    val session = database.quizDao().getSessionById(sessionId) ?: return@withContext
    if (!session.isCompleted) {
      database.quizDao().updateSession(session.copy(elapsedSeconds = elapsedSeconds))
    }
  }

  suspend fun submitAndCompleteSession(sessionId: String, finalElapsedSeconds: Int) = withContext(Dispatchers.IO) {
    val nowMs = System.currentTimeMillis()
    val todayIso = LocalDate.now().toString()

    database.withTransaction {
      val session = database.quizDao().getSessionById(sessionId) ?: return@withTransaction
      if (session.isCompleted) return@withTransaction

      val attempts = database.quizDao().getAttemptsForSession(sessionId)
      var answeredCount = 0
      var correctCount = 0

      for (att in attempts) {
        val sel = decodeIntList(att.selectedIndicesJson).sorted()
        val hasSel = sel.isNotEmpty()
        if (hasSel) answeredCount++

        val qState = database.questionDao().getQuestionWithState(att.questionId)
        val expected = qState?.let { decodeIntList(it.question.correctIndicesJson).sorted() } ?: emptyList()

        val wasAlreadyGraded = att.isCorrect != null
        val isCorr = if (hasSel) sel == expected else false
        if (isCorr) correctCount++

        if (!wasAlreadyGraded) {
          database.quizDao().updateAttempt(
            att.copy(
              isCorrect = isCorr,
              answeredAt = att.answeredAt ?: nowMs,
            )
          )
          // Only record wrong/daily stats for attempted questions (or unanswered in Timed Exam as wrong?
          // Record answered ones in daily activity, and in Timed Exam unanswered questions count against score
          // while only actually answered questions count towards questionsAnswered streak metric.)
          if (hasSel) {
            updateIncorrectAndDaily(
              questionId = att.questionId,
              selectedJson = att.selectedIndicesJson,
              isCorrect = isCorr,
              todayIso = todayIso,
              nowMs = nowMs,
            )
          }
        }
      }

      val scorePct = if (session.totalQuestions > 0) (correctCount * 100f) / session.totalQuestions else 0f
      database.quizDao().updateSession(
        session.copy(
          answeredCount = answeredCount,
          correctCount = correctCount,
          scorePercent = scorePct,
          elapsedSeconds = finalElapsedSeconds,
          isCompleted = true,
          completedAt = nowMs,
        )
      )

      // Increment session completion count & study seconds on daily_practice_activity
      val existingDay = database.analyticsDao().getDailyPractice(todayIso)
        ?: DailyPracticeEntity(dateIso = todayIso)
      val isExam = session.mode == QuizMode.TIMED_EXAM.dbValue
      database.analyticsDao().upsertDailyPractice(
        existingDay.copy(
          practiceQuizzesCompleted = existingDay.practiceQuizzesCompleted + if (!isExam) 1 else 0,
          timedExamsCompleted = existingDay.timedExamsCompleted + if (isExam) 1 else 0,
          studySeconds = existingDay.studySeconds + finalElapsedSeconds.coerceAtLeast(0),
        )
      )
    }
  }

  /**
   * Direct answer check from the Browse Question Detail study view: records attempt in a lightweight
   * daily study log / wrong-answer tracker if requested.
   */
  suspend fun recordQuickStudyCheck(questionId: String, selectedIndices: List<Int>, isCorrect: Boolean) =
    withContext(Dispatchers.IO) {
      val nowMs = System.currentTimeMillis()
      val todayIso = LocalDate.now().toString()
      val selJson = json.encodeToString(selectedIndices.distinct().sorted())
      database.withTransaction {
        updateIncorrectAndDaily(
          questionId = questionId,
          selectedJson = selJson,
          isCorrect = isCorrect,
          todayIso = todayIso,
          nowMs = nowMs,
        )
      }
    }

  private suspend fun updateIncorrectAndDaily(
    questionId: String,
    selectedJson: String,
    isCorrect: Boolean,
    todayIso: String,
    nowMs: Long,
  ) {
    val existingIncorrect = database.studyProgressDao().getIncorrectRecord(questionId)
    if (!isCorrect) {
      if (existingIncorrect == null) {
        database.studyProgressDao().upsertIncorrectRecord(
          IncorrectQuestionEntity(
            questionId = questionId,
            wrongCount = 1,
            correctAfterWrongStreak = 0,
            lastSelectedIndicesJson = selectedJson,
            lastWrongAt = nowMs,
            isResolved = false,
          )
        )
      } else {
        database.studyProgressDao().upsertIncorrectRecord(
          existingIncorrect.copy(
            wrongCount = existingIncorrect.wrongCount + 1,
            correctAfterWrongStreak = 0,
            lastSelectedIndicesJson = selectedJson,
            lastWrongAt = nowMs,
            isResolved = false,
          )
        )
      }
    } else if (existingIncorrect != null) {
      val nextStreak = existingIncorrect.correctAfterWrongStreak + 1
      database.studyProgressDao().upsertIncorrectRecord(
        existingIncorrect.copy(
          correctAfterWrongStreak = nextStreak,
          isResolved = true,
        )
      )
    }

    val existingDay = database.analyticsDao().getDailyPractice(todayIso)
      ?: DailyPracticeEntity(dateIso = todayIso)
    database.analyticsDao().upsertDailyPractice(
      existingDay.copy(
        questionsAnswered = existingDay.questionsAnswered + 1,
        correctAnswers = existingDay.correctAnswers + if (isCorrect) 1 else 0,
      )
    )
  }

  // --- Analytics & Streaks ---
  fun observeOverallStats(): Flow<OverallStatsRow> = database.analyticsDao().observeOverallStats()

  fun observeSubjectAnalytics(): Flow<List<SubjectAnalyticsRow>> =
    database.analyticsDao().observeSubjectAnalytics()

  fun observeChapterAnalytics(): Flow<List<ChapterAnalyticsRow>> =
    database.analyticsDao().observeChapterAnalytics()

  fun observeRecentDailyPractice(limitDays: Int = 30): Flow<List<DailyPracticeEntity>> =
    database.analyticsDao().observeRecentDailyPractice(limitDays)

  fun observeStreakSummary(): Flow<StreakSummary> =
    database.analyticsDao().observeActivePracticeDays().map { activeDays ->
      computeStreakSummary(activeDays)
    }

  internal fun computeStreakSummary(activeDays: List<DailyPracticeEntity>, today: LocalDate = LocalDate.now()): StreakSummary {
    if (activeDays.isEmpty()) return StreakSummary()
    val dayMap = activeDays.associateBy { runCatching { LocalDate.parse(it.dateIso) }.getOrNull() }
    val validDates = dayMap.keys.filterNotNull().sorted()
    if (validDates.isEmpty()) return StreakSummary()

    val todayEntry = dayMap[today]
    val practicedToday = todayEntry != null && todayEntry.questionsAnswered > 0

    // Compute current streak (counting from today if practiced today, or from yesterday if streak still active)
    var currentStreak = 0
    var cursor = if (practicedToday) today else today.minusDays(1)
    while (dayMap[cursor]?.let { it.questionsAnswered > 0 } == true) {
      currentStreak++
      cursor = cursor.minusDays(1)
    }

    // Compute longest streak across all recorded dates
    var longest = 0
    var run = 0
    var prev: LocalDate? = null
    for (d in validDates) {
      run = if (prev != null && ChronoUnit.DAYS.between(prev, d) == 1L) run + 1 else 1
      if (run > longest) longest = run
      prev = d
    }

    return StreakSummary(
      currentStreakDays = currentStreak,
      longestStreakDays = longest,
      practicedToday = practicedToday,
      todayQuestionsCount = todayEntry?.questionsAnswered ?: 0,
      todayCorrectCount = todayEntry?.correctAnswers ?: 0,
      totalActiveDays = validDates.size,
    )
  }

  // --- Settings, Backup/Restore, Import & Diagnostics ---
  suspend fun updateThemeMode(mode: com.entprep.offline.data.local.ThemeMode) = settingsRepo.updateThemeMode(mode)
  suspend fun updateInstantFeedback(enabled: Boolean) = settingsRepo.updateInstantFeedback(enabled)
  suspend fun updateShuffleOptions(enabled: Boolean) = settingsRepo.updateShuffleOptions(enabled)
  suspend fun updateDefaultExamConfig(count: Int, minutes: Int) = settingsRepo.updateDefaultExamConfig(count, minutes)

  suspend fun exportBackupToUri(uri: Uri): Int = backupManager.exportToUri(uri)
  suspend fun exportBackupJson(): String = backupManager.exportBackupJson()
  suspend fun restoreBackupFromUri(uri: Uri): RestoreSummary = backupManager.restoreFromUri(uri)
  suspend fun restoreBackupFromJson(raw: String): RestoreSummary = backupManager.restoreFromJson(raw)

  suspend fun importJsonBankFromUri(uri: Uri): ImportBankSummary = importer.importFromUri(uri)
  suspend fun importJsonBankFromString(raw: String, label: String): ImportBankSummary =
    importer.importFromJsonString(raw, label)

  suspend fun getStorageDiagnostics(): StorageDiagnostics = withContext(Dispatchers.IO) {
    val dbFile = context.getDatabasePath(EntDatabase.DATABASE_NAME)
    val bundledBySub = database.questionDao().getBundledCountsBySubject().associate { it.subjectName to it.count }
    val totalAll = database.questionDao().getTotalCount()
    val totalBundled = database.questionDao().getBundledTotalCount()
    val meta = database.metadataDao().getAll()
    StorageDiagnostics(
      databaseFilePath = dbFile.absolutePath,
      databaseSizeBytes = if (dbFile.exists()) dbFile.length() else 0L,
      earCount = bundledBySub["Ear"] ?: 0,
      noseCount = bundledBySub["Nose"] ?: 0,
      throatCount = bundledBySub["Throat"] ?: 0,
      totalBundledCount = totalBundled,
      totalAllCount = totalAll,
      customImportedCount = (totalAll - totalBundled).coerceAtLeast(0),
      metadataEntries = meta,
    )
  }

  fun decodeStringList(raw: String): List<String> =
    runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

  fun decodeIntList(raw: String): List<Int> =
    runCatching { json.decodeFromString<List<Int>>(raw) }.getOrDefault(emptyList())
}

fun QuestionEntity.parseOptions(json: Json = Json { ignoreUnknownKeys = true }): List<String> =
  runCatching { json.decodeFromString<List<String>>(optionsJson) }.getOrDefault(emptyList())

fun QuestionEntity.parseCorrectIndices(json: Json = Json { ignoreUnknownKeys = true }): List<Int> =
  runCatching { json.decodeFromString<List<Int>>(correctIndicesJson) }.getOrDefault(emptyList())

fun QuestionEntity.parsePdfStarredIndices(json: Json = Json { ignoreUnknownKeys = true }): List<Int> =
  runCatching { json.decodeFromString<List<Int>>(pdfStarredIndicesJson) }.getOrDefault(emptyList())

fun QuestionEntity.parseSourceTags(json: Json = Json { ignoreUnknownKeys = true }): List<String> =
  runCatching { json.decodeFromString<List<String>>(sourceTagsJson) }.getOrDefault(emptyList())
