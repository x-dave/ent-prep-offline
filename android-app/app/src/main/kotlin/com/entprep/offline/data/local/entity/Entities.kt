package com.entprep.offline.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "subjects")
data class SubjectEntity(
  @PrimaryKey
  @ColumnInfo(name = "name")
  val name: String,
  @ColumnInfo(name = "description")
  val description: String = "",
  @ColumnInfo(name = "sort_order")
  val sortOrder: Int = 0,
  @ColumnInfo(name = "is_bundled")
  val isBundled: Boolean = false,
  @ColumnInfo(name = "created_at")
  val createdAt: Long = 0L,
)

@Entity(
  tableName = "questions",
  foreignKeys = [
    ForeignKey(
      entity = SubjectEntity::class,
      parentColumns = ["name"],
      childColumns = ["subject_name"],
      onUpdate = ForeignKey.CASCADE,
      onDelete = ForeignKey.CASCADE,
    )
  ],
  indices = [
    Index(value = ["subject_name"]),
    Index(value = ["chapter_name"]),
    Index(value = ["subject_name", "chapter_name"]),
    Index(value = ["key_corrected"]),
    Index(value = ["is_bundled"]),
  ],
)
data class QuestionEntity(
  @PrimaryKey
  @ColumnInfo(name = "id")
  val id: String,
  @ColumnInfo(name = "subject_name")
  val subjectName: String,
  @ColumnInfo(name = "chapter_name")
  val chapterName: String,
  @ColumnInfo(name = "orig_num")
  val origNum: String,
  @ColumnInfo(name = "page")
  val page: Int = 0,
  @ColumnInfo(name = "title")
  val title: String,
  @ColumnInfo(name = "stem")
  val stem: String,
  @ColumnInfo(name = "options_json")
  val optionsJson: String,
  @ColumnInfo(name = "correct_indices_json")
  val correctIndicesJson: String,
  @ColumnInfo(name = "pdf_starred_indices_json")
  val pdfStarredIndicesJson: String,
  @ColumnInfo(name = "key_corrected")
  val keyCorrected: Boolean = false,
  @ColumnInfo(name = "is_single_select")
  val isSingleSelect: Boolean = true,
  @ColumnInfo(name = "shuffle_answers")
  val shuffleAnswers: Boolean = true,
  @ColumnInfo(name = "explanation")
  val explanation: String,
  @ColumnInfo(name = "general_feedback_html")
  val generalFeedbackHtml: String,
  @ColumnInfo(name = "source_tags_json")
  val sourceTagsJson: String,
  @ColumnInfo(name = "tags_json")
  val tagsJson: String,
  @ColumnInfo(name = "source_bank")
  val sourceBank: String = "bundled",
  @ColumnInfo(name = "is_bundled")
  val isBundled: Boolean = true,
  @ColumnInfo(name = "sort_index")
  val sortIndex: Int = 0,
  @ColumnInfo(name = "created_at")
  val createdAt: Long = 0L,
)

@Entity(
  tableName = "question_options",
  foreignKeys = [
    ForeignKey(
      entity = QuestionEntity::class,
      parentColumns = ["id"],
      childColumns = ["question_id"],
      onDelete = ForeignKey.CASCADE,
    )
  ],
  indices = [
    Index(value = ["question_id"]),
    Index(value = ["question_id", "option_index"], unique = true),
  ],
)
data class QuestionOptionEntity(
  @PrimaryKey(autoGenerate = true)
  @ColumnInfo(name = "id")
  val id: Long = 0L,
  @ColumnInfo(name = "question_id")
  val questionId: String,
  @ColumnInfo(name = "option_index")
  val optionIndex: Int,
  @ColumnInfo(name = "option_text")
  val optionText: String,
  @ColumnInfo(name = "is_correct")
  val isCorrect: Boolean,
)

@Entity(
  tableName = "bookmarks",
  foreignKeys = [
    ForeignKey(
      entity = QuestionEntity::class,
      parentColumns = ["id"],
      childColumns = ["question_id"],
      onDelete = ForeignKey.CASCADE,
    )
  ],
)
data class BookmarkEntity(
  @PrimaryKey
  @ColumnInfo(name = "question_id")
  val questionId: String,
  @ColumnInfo(name = "note")
  val note: String = "",
  @ColumnInfo(name = "created_at")
  val createdAt: Long,
)

@Entity(
  tableName = "incorrect_questions",
  foreignKeys = [
    ForeignKey(
      entity = QuestionEntity::class,
      parentColumns = ["id"],
      childColumns = ["question_id"],
      onDelete = ForeignKey.CASCADE,
    )
  ],
  indices = [
    Index(value = ["is_resolved"]),
    Index(value = ["last_wrong_at"]),
  ],
)
data class IncorrectQuestionEntity(
  @PrimaryKey
  @ColumnInfo(name = "question_id")
  val questionId: String,
  @ColumnInfo(name = "wrong_count")
  val wrongCount: Int = 1,
  @ColumnInfo(name = "correct_after_wrong_streak")
  val correctAfterWrongStreak: Int = 0,
  @ColumnInfo(name = "last_selected_indices_json")
  val lastSelectedIndicesJson: String = "[]",
  @ColumnInfo(name = "last_wrong_at")
  val lastWrongAt: Long,
  @ColumnInfo(name = "is_resolved")
  val isResolved: Boolean = false,
)

@Entity(
  tableName = "quiz_sessions",
  indices = [
    Index(value = ["mode"]),
    Index(value = ["is_completed"]),
    Index(value = ["started_at"]),
  ],
)
data class QuizSessionEntity(
  @PrimaryKey
  @ColumnInfo(name = "session_id")
  val sessionId: String,
  @ColumnInfo(name = "mode")
  val mode: String, // PRACTICE, TIMED_EXAM, INCORRECT_REVIEW, BOOKMARK_REVIEW
  @ColumnInfo(name = "title")
  val title: String,
  @ColumnInfo(name = "subject_filter")
  val subjectFilter: String = "ALL",
  @ColumnInfo(name = "chapter_filter")
  val chapterFilter: String = "ALL",
  @ColumnInfo(name = "total_questions")
  val totalQuestions: Int,
  @ColumnInfo(name = "answered_count")
  val answeredCount: Int = 0,
  @ColumnInfo(name = "correct_count")
  val correctCount: Int = 0,
  @ColumnInfo(name = "score_percent")
  val scorePercent: Float = 0f,
  @ColumnInfo(name = "time_limit_seconds")
  val timeLimitSeconds: Int? = null,
  @ColumnInfo(name = "elapsed_seconds")
  val elapsedSeconds: Int = 0,
  @ColumnInfo(name = "is_completed")
  val isCompleted: Boolean = false,
  @ColumnInfo(name = "started_at")
  val startedAt: Long,
  @ColumnInfo(name = "completed_at")
  val completedAt: Long? = null,
)

@Entity(
  tableName = "quiz_attempts",
  foreignKeys = [
    ForeignKey(
      entity = QuizSessionEntity::class,
      parentColumns = ["session_id"],
      childColumns = ["session_id"],
      onDelete = ForeignKey.CASCADE,
    ),
    ForeignKey(
      entity = QuestionEntity::class,
      parentColumns = ["id"],
      childColumns = ["question_id"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  indices = [
    Index(value = ["session_id"]),
    Index(value = ["question_id"]),
    Index(value = ["session_id", "question_order"], unique = true),
  ],
)
data class QuizAttemptEntity(
  @PrimaryKey(autoGenerate = true)
  @ColumnInfo(name = "attempt_id")
  val attemptId: Long = 0L,
  @ColumnInfo(name = "session_id")
  val sessionId: String,
  @ColumnInfo(name = "question_id")
  val questionId: String,
  @ColumnInfo(name = "question_order")
  val questionOrder: Int,
  @ColumnInfo(name = "selected_indices_json")
  val selectedIndicesJson: String = "[]",
  @ColumnInfo(name = "displayed_order_json")
  val displayedOrderJson: String = "[]",
  @ColumnInfo(name = "is_correct")
  val isCorrect: Boolean? = null,
  @ColumnInfo(name = "is_flagged")
  val isFlagged: Boolean = false,
  @ColumnInfo(name = "time_spent_seconds")
  val timeSpentSeconds: Int = 0,
  @ColumnInfo(name = "answered_at")
  val answeredAt: Long? = null,
)

@Entity(tableName = "daily_practice_activity")
data class DailyPracticeEntity(
  @PrimaryKey
  @ColumnInfo(name = "date_iso")
  val dateIso: String,
  @ColumnInfo(name = "questions_answered")
  val questionsAnswered: Int = 0,
  @ColumnInfo(name = "correct_answers")
  val correctAnswers: Int = 0,
  @ColumnInfo(name = "practice_quizzes_completed")
  val practiceQuizzesCompleted: Int = 0,
  @ColumnInfo(name = "timed_exams_completed")
  val timedExamsCompleted: Int = 0,
  @ColumnInfo(name = "study_seconds")
  val studySeconds: Int = 0,
)

@Entity(tableName = "database_metadata")
data class DatabaseMetadataEntity(
  @PrimaryKey
  @ColumnInfo(name = "meta_key")
  val metaKey: String,
  @ColumnInfo(name = "meta_value")
  val metaValue: String,
)
