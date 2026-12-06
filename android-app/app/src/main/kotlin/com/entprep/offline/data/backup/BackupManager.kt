package com.entprep.offline.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.SettingsRepository
import com.entprep.offline.data.local.entity.BookmarkEntity
import com.entprep.offline.data.local.entity.DailyPracticeEntity
import com.entprep.offline.data.local.entity.IncorrectQuestionEntity
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuestionOptionEntity
import com.entprep.offline.data.local.entity.QuizAttemptEntity
import com.entprep.offline.data.local.entity.QuizSessionEntity
import com.entprep.offline.data.local.entity.SubjectEntity
import com.entprep.offline.data.local.model.BackupBookmarkDto
import com.entprep.offline.data.local.model.BackupDailyPracticeDto
import com.entprep.offline.data.local.model.BackupIncorrectDto
import com.entprep.offline.data.local.model.BackupQuestionDto
import com.entprep.offline.data.local.model.BackupQuizAttemptDto
import com.entprep.offline.data.local.model.BackupQuizSessionDto
import com.entprep.offline.data.local.model.BackupSubjectDto
import com.entprep.offline.data.local.model.EntBackupPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class RestoreSummary(
  val customSubjectsRestored: Int,
  val customQuestionsRestored: Int,
  val bookmarksRestored: Int,
  val incorrectRestored: Int,
  val sessionsRestored: Int,
  val attemptsRestored: Int,
  val dailyDaysRestored: Int,
)

class BackupManager(
  private val context: Context,
  private val database: EntDatabase,
  private val settingsRepo: SettingsRepository,
) {
  private val json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
    val dao = database.backupRestoreDao()
    val bundledCount = database.questionDao().getBundledTotalCount()
    val settings = settingsRepo.settingsFlow.first()

    val customSubjects = dao.getCustomSubjects().map {
      BackupSubjectDto(it.name, it.description, it.sortOrder, it.createdAt)
    }

    val customQuestions = dao.getCustomQuestions().map { q ->
      BackupQuestionDto(
        id = q.id,
        subjectName = q.subjectName,
        chapterName = q.chapterName,
        origNum = q.origNum,
        page = q.page,
        title = q.title,
        stem = q.stem,
        options = runCatching { json.decodeFromString<List<String>>(q.optionsJson) }.getOrDefault(emptyList()),
        correctIndices = runCatching { json.decodeFromString<List<Int>>(q.correctIndicesJson) }.getOrDefault(emptyList()),
        pdfStarredIndices = runCatching { json.decodeFromString<List<Int>>(q.pdfStarredIndicesJson) }.getOrDefault(emptyList()),
        keyCorrected = q.keyCorrected,
        isSingleSelect = q.isSingleSelect,
        shuffleAnswers = q.shuffleAnswers,
        explanation = q.explanation,
        generalFeedbackHtml = q.generalFeedbackHtml,
        sourceTags = runCatching { json.decodeFromString<List<String>>(q.sourceTagsJson) }.getOrDefault(emptyList()),
        tags = runCatching { json.decodeFromString<List<String>>(q.tagsJson) }.getOrDefault(emptyList()),
        sourceBank = q.sourceBank,
        sortIndex = q.sortIndex,
        createdAt = q.createdAt,
      )
    }

    val bookmarks = dao.getAllBookmarks().map {
      BackupBookmarkDto(it.questionId, it.note, it.createdAt)
    }

    val incorrect = dao.getAllIncorrect().map {
      BackupIncorrectDto(
        questionId = it.questionId,
        wrongCount = it.wrongCount,
        correctAfterWrongStreak = it.correctAfterWrongStreak,
        lastSelectedIndicesJson = it.lastSelectedIndicesJson,
        lastWrongAt = it.lastWrongAt,
        isResolved = it.isResolved,
      )
    }

    val sessions = dao.getAllSessions().map {
      BackupQuizSessionDto(
        sessionId = it.sessionId,
        mode = it.mode,
        title = it.title,
        subjectFilter = it.subjectFilter,
        chapterFilter = it.chapterFilter,
        totalQuestions = it.totalQuestions,
        answeredCount = it.answeredCount,
        correctCount = it.correctCount,
        scorePercent = it.scorePercent,
        timeLimitSeconds = it.timeLimitSeconds,
        elapsedSeconds = it.elapsedSeconds,
        isCompleted = it.isCompleted,
        startedAt = it.startedAt,
        completedAt = it.completedAt,
      )
    }

    val attempts = dao.getAllAttempts().map {
      BackupQuizAttemptDto(
        sessionId = it.sessionId,
        questionId = it.questionId,
        questionOrder = it.questionOrder,
        selectedIndicesJson = it.selectedIndicesJson,
        displayedOrderJson = it.displayedOrderJson,
        isCorrect = it.isCorrect,
        isFlagged = it.isFlagged,
        timeSpentSeconds = it.timeSpentSeconds,
        answeredAt = it.answeredAt,
      )
    }

    val daily = dao.getAllDailyPractice().map {
      BackupDailyPracticeDto(
        dateIso = it.dateIso,
        questionsAnswered = it.questionsAnswered,
        correctAnswers = it.correctAnswers,
        practiceQuizzesCompleted = it.practiceQuizzesCompleted,
        timedExamsCompleted = it.timedExamsCompleted,
        studySeconds = it.studySeconds,
      )
    }

    val payload = EntBackupPayload(
      schemaVersion = 1,
      exportedAtEpochMs = System.currentTimeMillis(),
      bundledQuestionCount = bundledCount,
      customSubjects = customSubjects,
      customQuestions = customQuestions,
      bookmarks = bookmarks,
      incorrectQuestions = incorrect,
      quizSessions = sessions,
      quizAttempts = attempts,
      dailyPractice = daily,
      settings = settings,
    )

    json.encodeToString(payload)
  }

  suspend fun exportToUri(uri: Uri): Int = withContext(Dispatchers.IO) {
    val content = exportBackupJson()
    context.contentResolver.openOutputStream(uri)?.use { os ->
      os.write(content.toByteArray(Charsets.UTF_8))
      os.flush()
    } ?: error("Unable to open local backup destination")
    content.length
  }

  suspend fun restoreFromUri(uri: Uri): RestoreSummary = withContext(Dispatchers.IO) {
    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
      ?: error("Unable to read selected backup file")
    restoreFromJson(raw)
  }

  suspend fun restoreFromJson(rawJson: String): RestoreSummary = withContext(Dispatchers.IO) {
    val payload = json.decodeFromString<EntBackupPayload>(rawJson)
    require(payload.schemaVersion == 1) { "Unsupported backup schema version: ${payload.schemaVersion}" }

    val dao = database.backupRestoreDao()
    val validQuestionIds = HashSet<String>()

    database.withTransaction {
      // Preserve bundled questions; clear mutable user state & custom banks before restoring
      dao.clearAttempts()
      dao.clearSessions()
      dao.clearIncorrect()
      dao.clearBookmarks()
      dao.clearDailyPractice()
      dao.clearCustomQuestions()
      dao.clearCustomSubjects()

      if (payload.customSubjects.isNotEmpty()) {
        dao.insertSubjects(
          payload.customSubjects.map {
            SubjectEntity(
              name = it.name,
              description = it.description,
              sortOrder = it.sortOrder,
              isBundled = false,
              createdAt = it.createdAt,
            )
          }
        )
      }

      if (payload.customQuestions.isNotEmpty()) {
        val qEntities = ArrayList<QuestionEntity>(payload.customQuestions.size)
        val oEntities = ArrayList<QuestionOptionEntity>(payload.customQuestions.size * 4)
        for (cq in payload.customQuestions) {
          val corrSet = cq.correctIndices.toSet()
          qEntities.add(
            QuestionEntity(
              id = cq.id,
              subjectName = cq.subjectName,
              chapterName = cq.chapterName,
              origNum = cq.origNum,
              page = cq.page,
              title = cq.title,
              stem = cq.stem,
              optionsJson = json.encodeToString(cq.options),
              correctIndicesJson = json.encodeToString(cq.correctIndices),
              pdfStarredIndicesJson = json.encodeToString(cq.pdfStarredIndices),
              keyCorrected = cq.keyCorrected,
              isSingleSelect = cq.isSingleSelect,
              shuffleAnswers = cq.shuffleAnswers,
              explanation = cq.explanation,
              generalFeedbackHtml = cq.generalFeedbackHtml,
              sourceTagsJson = json.encodeToString(cq.sourceTags),
              tagsJson = json.encodeToString(cq.tags),
              sourceBank = cq.sourceBank,
              isBundled = false,
              sortIndex = cq.sortIndex,
              createdAt = cq.createdAt,
            )
          )
          cq.options.forEachIndexed { idx, optText ->
            oEntities.add(
              QuestionOptionEntity(
                questionId = cq.id,
                optionIndex = idx,
                optionText = optText,
                isCorrect = idx in corrSet,
              )
            )
          }
        }
        dao.insertQuestions(qEntities)
        dao.insertOptions(oEntities)
      }

      // Query all valid IDs currently in Room so dangling references don't violate FKs
      val allIds = database.questionDao().getCandidateQuestionIds(
        useSubjectList = false,
        subjects = listOf(""),
        chapter = "ALL",
        sourceTag = "ALL",
        filterMode = "ALL",
      )
      validQuestionIds.addAll(allIds)

      val validBookmarks = payload.bookmarks.filter { it.questionId in validQuestionIds }.map {
        BookmarkEntity(it.questionId, it.note, it.createdAt)
      }
      if (validBookmarks.isNotEmpty()) dao.insertBookmarks(validBookmarks)

      val validIncorrect = payload.incorrectQuestions.filter { it.questionId in validQuestionIds }.map {
        IncorrectQuestionEntity(
          questionId = it.questionId,
          wrongCount = it.wrongCount,
          correctAfterWrongStreak = it.correctAfterWrongStreak,
          lastSelectedIndicesJson = it.lastSelectedIndicesJson,
          lastWrongAt = it.lastWrongAt,
          isResolved = it.isResolved,
        )
      }
      if (validIncorrect.isNotEmpty()) dao.insertIncorrect(validIncorrect)

      val validSessions = payload.quizSessions.map {
        QuizSessionEntity(
          sessionId = it.sessionId,
          mode = it.mode,
          title = it.title,
          subjectFilter = it.subjectFilter,
          chapterFilter = it.chapterFilter,
          totalQuestions = it.totalQuestions,
          answeredCount = it.answeredCount,
          correctCount = it.correctCount,
          scorePercent = it.scorePercent,
          timeLimitSeconds = it.timeLimitSeconds,
          elapsedSeconds = it.elapsedSeconds,
          isCompleted = it.isCompleted,
          startedAt = it.startedAt,
          completedAt = it.completedAt,
        )
      }
      if (validSessions.isNotEmpty()) dao.insertSessions(validSessions)

      val sessionIds = validSessions.map { it.sessionId }.toSet()
      val validAttempts = payload.quizAttempts.filter {
        it.questionId in validQuestionIds && it.sessionId in sessionIds
      }.map {
        QuizAttemptEntity(
          sessionId = it.sessionId,
          questionId = it.questionId,
          questionOrder = it.questionOrder,
          selectedIndicesJson = it.selectedIndicesJson,
          displayedOrderJson = it.displayedOrderJson,
          isCorrect = it.isCorrect,
          isFlagged = it.isFlagged,
          timeSpentSeconds = it.timeSpentSeconds,
          answeredAt = it.answeredAt,
        )
      }
      if (validAttempts.isNotEmpty()) dao.insertAttempts(validAttempts)

      val validDaily = payload.dailyPractice.map {
        DailyPracticeEntity(
          dateIso = it.dateIso,
          questionsAnswered = it.questionsAnswered,
          correctAnswers = it.correctAnswers,
          practiceQuizzesCompleted = it.practiceQuizzesCompleted,
          timedExamsCompleted = it.timedExamsCompleted,
          studySeconds = it.studySeconds,
        )
      }
      if (validDaily.isNotEmpty()) dao.insertDailyPractice(validDaily)
    }

    settingsRepo.applyRestoredSettings(payload.settings)

    RestoreSummary(
      customSubjectsRestored = payload.customSubjects.size,
      customQuestionsRestored = payload.customQuestions.size,
      bookmarksRestored = payload.bookmarks.count { it.questionId in validQuestionIds },
      incorrectRestored = payload.incorrectQuestions.count { it.questionId in validQuestionIds },
      sessionsRestored = payload.quizSessions.size,
      attemptsRestored = payload.quizAttempts.count { it.questionId in validQuestionIds },
      dailyDaysRestored = payload.dailyPractice.size,
    )
  }
}
