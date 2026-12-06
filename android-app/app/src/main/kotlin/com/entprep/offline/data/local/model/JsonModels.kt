package com.entprep.offline.data.local.model

import com.entprep.offline.data.local.AppSettings
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BundledQuestionJson(
  val id: String,
  val section: String,
  val chapter: String = "General",
  @SerialName("orig_num") val origNum: String = "",
  val page: Int = 0,
  @SerialName("source_tags") val sourceTags: List<String> = emptyList(),
  val title: String = "",
  val stem: String,
  val options: List<String>,
  @SerialName("correct_indices") val correctIndices: List<Int>,
  @SerialName("pdf_starred_indices") val pdfStarredIndices: List<Int> = emptyList(),
  @SerialName("key_corrected") val keyCorrected: Boolean = false,
  val single: Boolean = true,
  val shuffleanswers: Boolean = true,
  val explanation: String = "",
  @SerialName("generalfeedback_html") val generalFeedbackHtml: String = "",
  val tags: List<String> = emptyList(),
)

@Serializable
data class ImportBankEnvelopeJson(
  val subject: String? = null,
  val description: String? = null,
  val chapter: String? = null,
  val questions: List<ImportQuestionJson>,
)

@Serializable
data class ImportQuestionJson(
  val id: String? = null,
  val subject: String? = null,
  val section: String? = null,
  val chapter: String? = null,
  @SerialName("orig_num") val origNum: String? = null,
  val stem: String,
  val options: List<String>,
  @SerialName("correct_indices") val correctIndices: List<Int>? = null,
  val correctIndex: Int? = null,
  val explanation: String = "",
  val sourceTags: List<String>? = null,
  @SerialName("source_tags") val sourceTagsSnake: List<String>? = null,
  val shuffleAnswers: Boolean? = null,
  val shuffleanswers: Boolean? = null,
)

@Serializable
data class BackupSubjectDto(
  val name: String,
  val description: String,
  val sortOrder: Int,
  val createdAt: Long,
)

@Serializable
data class BackupQuestionDto(
  val id: String,
  val subjectName: String,
  val chapterName: String,
  val origNum: String,
  val page: Int,
  val title: String,
  val stem: String,
  val options: List<String>,
  val correctIndices: List<Int>,
  val pdfStarredIndices: List<Int>,
  val keyCorrected: Boolean,
  val isSingleSelect: Boolean,
  val shuffleAnswers: Boolean,
  val explanation: String,
  val generalFeedbackHtml: String,
  val sourceTags: List<String>,
  val tags: List<String>,
  val sourceBank: String,
  val sortIndex: Int,
  val createdAt: Long,
)

@Serializable
data class BackupBookmarkDto(
  val questionId: String,
  val note: String,
  val createdAt: Long,
)

@Serializable
data class BackupIncorrectDto(
  val questionId: String,
  val wrongCount: Int,
  val correctAfterWrongStreak: Int,
  val lastSelectedIndicesJson: String,
  val lastWrongAt: Long,
  val isResolved: Boolean,
)

@Serializable
data class BackupQuizSessionDto(
  val sessionId: String,
  val mode: String,
  val title: String,
  val subjectFilter: String,
  val chapterFilter: String,
  val totalQuestions: Int,
  val answeredCount: Int,
  val correctCount: Int,
  val scorePercent: Float,
  val timeLimitSeconds: Int?,
  val elapsedSeconds: Int,
  val isCompleted: Boolean,
  val startedAt: Long,
  val completedAt: Long?,
)

@Serializable
data class BackupQuizAttemptDto(
  val sessionId: String,
  val questionId: String,
  val questionOrder: Int,
  val selectedIndicesJson: String,
  val displayedOrderJson: String,
  val isCorrect: Boolean?,
  val isFlagged: Boolean,
  val timeSpentSeconds: Int,
  val answeredAt: Long?,
)

@Serializable
data class BackupDailyPracticeDto(
  val dateIso: String,
  val questionsAnswered: Int,
  val correctAnswers: Int,
  val practiceQuizzesCompleted: Int,
  val timedExamsCompleted: Int,
  val studySeconds: Int,
)

@Serializable
data class EntBackupPayload(
  val schemaVersion: Int = 1,
  val appName: String = "ENT Prep Offline",
  val exportedAtEpochMs: Long,
  val bundledQuestionCount: Int,
  val customSubjects: List<BackupSubjectDto> = emptyList(),
  val customQuestions: List<BackupQuestionDto> = emptyList(),
  val bookmarks: List<BackupBookmarkDto> = emptyList(),
  val incorrectQuestions: List<BackupIncorrectDto> = emptyList(),
  val quizSessions: List<BackupQuizSessionDto> = emptyList(),
  val quizAttempts: List<BackupQuizAttemptDto> = emptyList(),
  val dailyPractice: List<BackupDailyPracticeDto> = emptyList(),
  val settings: AppSettings = AppSettings(),
)
