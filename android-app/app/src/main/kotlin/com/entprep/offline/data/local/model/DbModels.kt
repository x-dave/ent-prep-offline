package com.entprep.offline.data.local.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Relation
import com.entprep.offline.data.local.entity.BookmarkEntity
import com.entprep.offline.data.local.entity.IncorrectQuestionEntity
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuestionOptionEntity
import com.entprep.offline.data.local.entity.QuizAttemptEntity

data class SubjectCountRow(
  @ColumnInfo(name = "subject_name") val subjectName: String,
  @ColumnInfo(name = "cnt") val count: Int,
)

data class ChapterCountRow(
  @ColumnInfo(name = "subject_name") val subjectName: String,
  @ColumnInfo(name = "chapter_name") val chapterName: String,
  @ColumnInfo(name = "cnt") val count: Int,
)

data class SubjectSummaryRow(
  @ColumnInfo(name = "name") val name: String,
  @ColumnInfo(name = "description") val description: String,
  @ColumnInfo(name = "sort_order") val sortOrder: Int,
  @ColumnInfo(name = "is_bundled") val isBundled: Boolean,
  @ColumnInfo(name = "total_questions") val totalQuestions: Int,
  @ColumnInfo(name = "attempted_questions") val attemptedQuestions: Int,
  @ColumnInfo(name = "correct_questions") val correctQuestions: Int,
  @ColumnInfo(name = "bookmarked_questions") val bookmarkedQuestions: Int,
  @ColumnInfo(name = "incorrect_questions") val incorrectQuestions: Int,
)

data class QuestionWithState(
  @Embedded val question: QuestionEntity,
  @Relation(
    parentColumn = "id",
    entityColumn = "question_id",
  )
  val optionEntities: List<QuestionOptionEntity>,
  @Relation(
    parentColumn = "id",
    entityColumn = "question_id",
  )
  val bookmark: BookmarkEntity?,
  @Relation(
    parentColumn = "id",
    entityColumn = "question_id",
  )
  val incorrectRecord: IncorrectQuestionEntity?,
)

data class QuestionBrowseRow(
  @Embedded val question: QuestionEntity,
  @ColumnInfo(name = "is_bookmarked") val isBookmarked: Boolean,
  @ColumnInfo(name = "bookmark_note") val bookmarkNote: String?,
  @ColumnInfo(name = "wrong_count") val wrongCount: Int?,
  @ColumnInfo(name = "is_incorrect_unresolved") val isIncorrectUnresolved: Boolean,
  @ColumnInfo(name = "was_attempted") val wasAttempted: Boolean,
  @ColumnInfo(name = "ever_correct") val everCorrect: Boolean,
)

data class AttemptWithQuestion(
  @Embedded val attempt: QuizAttemptEntity,
  @Relation(
    entity = QuestionEntity::class,
    parentColumn = "question_id",
    entityColumn = "id",
  )
  val questionWithState: QuestionWithState,
)

data class OverallStatsRow(
  @ColumnInfo(name = "total_questions") val totalQuestions: Int,
  @ColumnInfo(name = "bundled_questions") val bundledQuestions: Int,
  @ColumnInfo(name = "imported_questions") val importedQuestions: Int,
  @ColumnInfo(name = "attempted_unique") val attemptedUnique: Int,
  @ColumnInfo(name = "correct_unique") val correctUnique: Int,
  @ColumnInfo(name = "total_attempts") val totalAttempts: Int,
  @ColumnInfo(name = "total_correct_attempts") val totalCorrectAttempts: Int,
  @ColumnInfo(name = "bookmark_count") val bookmarkCount: Int,
  @ColumnInfo(name = "unresolved_incorrect_count") val unresolvedIncorrectCount: Int,
  @ColumnInfo(name = "completed_practice_count") val completedPracticeCount: Int,
  @ColumnInfo(name = "completed_exam_count") val completedExamCount: Int,
  @ColumnInfo(name = "avg_exam_score") val avgExamScore: Float,
  @ColumnInfo(name = "best_exam_score") val bestExamScore: Float,
)

data class SubjectAnalyticsRow(
  @ColumnInfo(name = "subject_name") val subjectName: String,
  @ColumnInfo(name = "total_questions") val totalQuestions: Int,
  @ColumnInfo(name = "attempted_unique") val attemptedUnique: Int,
  @ColumnInfo(name = "total_attempts") val totalAttempts: Int,
  @ColumnInfo(name = "correct_attempts") val correctAttempts: Int,
  @ColumnInfo(name = "unresolved_incorrect") val unresolvedIncorrect: Int,
)

data class ChapterAnalyticsRow(
  @ColumnInfo(name = "subject_name") val subjectName: String,
  @ColumnInfo(name = "chapter_name") val chapterName: String,
  @ColumnInfo(name = "total_questions") val totalQuestions: Int,
  @ColumnInfo(name = "total_attempts") val totalAttempts: Int,
  @ColumnInfo(name = "correct_attempts") val correctAttempts: Int,
)
