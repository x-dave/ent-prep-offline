package com.entprep.offline.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.entprep.offline.data.local.entity.BookmarkEntity
import com.entprep.offline.data.local.entity.DailyPracticeEntity
import com.entprep.offline.data.local.entity.DatabaseMetadataEntity
import com.entprep.offline.data.local.entity.IncorrectQuestionEntity
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuestionOptionEntity
import com.entprep.offline.data.local.entity.QuizAttemptEntity
import com.entprep.offline.data.local.entity.QuizSessionEntity
import com.entprep.offline.data.local.entity.SubjectEntity
import com.entprep.offline.data.local.model.AttemptWithQuestion
import com.entprep.offline.data.local.model.ChapterAnalyticsRow
import com.entprep.offline.data.local.model.ChapterCountRow
import com.entprep.offline.data.local.model.OverallStatsRow
import com.entprep.offline.data.local.model.QuestionBrowseRow
import com.entprep.offline.data.local.model.QuestionWithState
import com.entprep.offline.data.local.model.SubjectAnalyticsRow
import com.entprep.offline.data.local.model.SubjectCountRow
import com.entprep.offline.data.local.model.SubjectSummaryRow
import kotlinx.coroutines.flow.Flow

@Dao
interface SubjectDao {
  @Query("SELECT * FROM subjects ORDER BY sort_order ASC, name ASC")
  fun observeAllSubjects(): Flow<List<SubjectEntity>>

  @Query("SELECT * FROM subjects ORDER BY sort_order ASC, name ASC")
  suspend fun getAllSubjects(): List<SubjectEntity>

  @Query(
    """
    SELECT
      s.name AS name,
      s.description AS description,
      s.sort_order AS sort_order,
      s.is_bundled AS is_bundled,
      COUNT(DISTINCT q.id) AS total_questions,
      COUNT(DISTINCT CASE WHEN qa.is_correct IS NOT NULL THEN q.id END) AS attempted_questions,
      COUNT(DISTINCT CASE WHEN qa.is_correct = 1 THEN q.id END) AS correct_questions,
      COUNT(DISTINCT b.question_id) AS bookmarked_questions,
      COUNT(DISTINCT CASE WHEN iq.question_id IS NOT NULL AND iq.is_resolved = 0 THEN q.id END) AS incorrect_questions
    FROM subjects s
    LEFT JOIN questions q ON q.subject_name = s.name
    LEFT JOIN bookmarks b ON b.question_id = q.id
    LEFT JOIN incorrect_questions iq ON iq.question_id = q.id
    LEFT JOIN quiz_attempts qa ON qa.question_id = q.id
    GROUP BY s.name
    ORDER BY s.sort_order ASC, s.name ASC
    """
  )
  fun observeSubjectsWithStats(): Flow<List<SubjectSummaryRow>>

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertSubjectIgnore(subject: SubjectEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertSubjects(subjects: List<SubjectEntity>)
}

@Dao
interface QuestionDao {
  @Query("SELECT COUNT(*) FROM questions")
  suspend fun getTotalCount(): Int

  @Query("SELECT COUNT(*) FROM questions WHERE is_bundled = 1")
  suspend fun getBundledTotalCount(): Int

  @Query("SELECT subject_name, COUNT(*) AS cnt FROM questions WHERE is_bundled = 1 GROUP BY subject_name")
  suspend fun getBundledCountsBySubject(): List<SubjectCountRow>

  @Query("SELECT subject_name, COUNT(*) AS cnt FROM questions GROUP BY subject_name ORDER BY subject_name ASC")
  suspend fun getAllCountsBySubject(): List<SubjectCountRow>

  @Query(
    """
    SELECT subject_name, chapter_name, COUNT(*) AS cnt
    FROM questions
    WHERE (:subjectName = 'ALL' OR subject_name = :subjectName)
    GROUP BY subject_name, chapter_name
    ORDER BY subject_name ASC, chapter_name ASC
    """
  )
  fun observeChaptersWithCounts(subjectName: String): Flow<List<ChapterCountRow>>

  @Query(
    """
    SELECT subject_name, chapter_name, COUNT(*) AS cnt
    FROM questions
    WHERE (:subjectName = 'ALL' OR subject_name = :subjectName)
    GROUP BY subject_name, chapter_name
    ORDER BY subject_name ASC, chapter_name ASC
    """
  )
  suspend fun getChaptersWithCounts(subjectName: String): List<ChapterCountRow>

  @Query("SELECT DISTINCT source_tags_json FROM questions WHERE source_tags_json != '[]'")
  suspend fun getDistinctSourceTagsJson(): List<String>

  @Query(
    """
    SELECT
      q.*,
      CASE WHEN b.question_id IS NOT NULL THEN 1 ELSE 0 END AS is_bookmarked,
      b.note AS bookmark_note,
      iq.wrong_count AS wrong_count,
      CASE WHEN iq.question_id IS NOT NULL AND iq.is_resolved = 0 THEN 1 ELSE 0 END AS is_incorrect_unresolved,
      CASE WHEN EXISTS (
        SELECT 1 FROM quiz_attempts qa WHERE qa.question_id = q.id AND qa.is_correct IS NOT NULL
      ) THEN 1 ELSE 0 END AS was_attempted,
      CASE WHEN EXISTS (
        SELECT 1 FROM quiz_attempts qa WHERE qa.question_id = q.id AND qa.is_correct = 1
      ) THEN 1 ELSE 0 END AS ever_correct
    FROM questions q
    LEFT JOIN bookmarks b ON b.question_id = q.id
    LEFT JOIN incorrect_questions iq ON iq.question_id = q.id
    WHERE (:subject = 'ALL' OR q.subject_name = :subject)
      AND (:chapter = 'ALL' OR q.chapter_name = :chapter)
      AND (:sourceTag = 'ALL' OR q.source_tags_json LIKE '%"' || :sourceTag || '"%')
      AND (:bookmarkedOnly = 0 OR b.question_id IS NOT NULL)
      AND (:incorrectOnly = 0 OR (iq.question_id IS NOT NULL AND iq.is_resolved = 0))
      AND (:keyCorrectedOnly = 0 OR q.key_corrected = 1)
      AND (:unattemptedOnly = 0 OR NOT EXISTS (
        SELECT 1 FROM quiz_attempts qa WHERE qa.question_id = q.id AND qa.is_correct IS NOT NULL
      ))
      AND (:searchQuery = '' OR (
        q.stem LIKE '%' || :searchQuery || '%'
        OR q.options_json LIKE '%' || :searchQuery || '%'
        OR q.explanation LIKE '%' || :searchQuery || '%'
        OR q.chapter_name LIKE '%' || :searchQuery || '%'
        OR q.id LIKE '%' || :searchQuery || '%'
        OR q.orig_num LIKE '%' || :searchQuery || '%'
      ))
    ORDER BY q.subject_name ASC, q.sort_index ASC, q.id ASC
    """
  )
  fun observeFilteredQuestions(
    subject: String,
    chapter: String,
    sourceTag: String,
    bookmarkedOnly: Boolean,
    incorrectOnly: Boolean,
    keyCorrectedOnly: Boolean,
    unattemptedOnly: Boolean,
    searchQuery: String,
  ): Flow<List<QuestionBrowseRow>>

  @Transaction
  @Query("SELECT * FROM questions WHERE id = :questionId LIMIT 1")
  fun observeQuestionWithState(questionId: String): Flow<QuestionWithState?>

  @Transaction
  @Query("SELECT * FROM questions WHERE id = :questionId LIMIT 1")
  suspend fun getQuestionWithState(questionId: String): QuestionWithState?

  @Query("SELECT * FROM question_options WHERE question_id = :questionId ORDER BY option_index ASC")
  suspend fun getOptionsForQuestion(questionId: String): List<QuestionOptionEntity>

  @Query(
    """
    SELECT q.id FROM questions q
    LEFT JOIN bookmarks b ON b.question_id = q.id
    LEFT JOIN incorrect_questions iq ON iq.question_id = q.id
    WHERE (:useSubjectList = 0 OR q.subject_name IN (:subjects))
      AND (:chapter = 'ALL' OR q.chapter_name = :chapter)
      AND (:sourceTag = 'ALL' OR q.source_tags_json LIKE '%"' || :sourceTag || '"%')
      AND (:filterMode != 'BOOKMARKED' OR b.question_id IS NOT NULL)
      AND (:filterMode != 'INCORRECT' OR (iq.question_id IS NOT NULL AND iq.is_resolved = 0))
      AND (:filterMode != 'KEY_CORRECTED' OR q.key_corrected = 1)
      AND (:filterMode != 'UNATTEMPTED' OR NOT EXISTS (
        SELECT 1 FROM quiz_attempts qa WHERE qa.question_id = q.id AND qa.is_correct IS NOT NULL
      ))
    ORDER BY q.subject_name ASC, q.sort_index ASC, q.id ASC
    """
  )
  suspend fun getCandidateQuestionIds(
    useSubjectList: Boolean,
    subjects: List<String>,
    chapter: String,
    sourceTag: String,
    filterMode: String, // ALL, UNATTEMPTED, BOOKMARKED, INCORRECT, KEY_CORRECTED
  ): List<String>

  @Query("SELECT id FROM questions WHERE id IN (:ids)")
  suspend fun findExistingIds(ids: List<String>): List<String>

  @Query("SELECT COALESCE(MAX(sort_index), 0) FROM questions WHERE subject_name = :subjectName")
  suspend fun getMaxSortIndexForSubject(subjectName: String): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertQuestions(questions: List<QuestionEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertOptions(options: List<QuestionOptionEntity>)

  @Query("DELETE FROM questions WHERE is_bundled = 0")
  suspend fun deleteAllImportedQuestions()
}

@Dao
interface StudyProgressDao {
  @Query("SELECT * FROM bookmarks WHERE question_id = :questionId LIMIT 1")
  suspend fun getBookmark(questionId: String): BookmarkEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBookmark(bookmark: BookmarkEntity)

  @Query("DELETE FROM bookmarks WHERE question_id = :questionId")
  suspend fun deleteBookmark(questionId: String)

  @Query("UPDATE bookmarks SET note = :note WHERE question_id = :questionId")
  suspend fun updateBookmarkNote(questionId: String, note: String)

  @Transaction
  @Query(
    """
    SELECT q.* FROM questions q
    INNER JOIN bookmarks b ON b.question_id = q.id
    ORDER BY b.created_at DESC
    """
  )
  fun observeBookmarkedQuestions(): Flow<List<QuestionWithState>>

  @Query("SELECT * FROM incorrect_questions WHERE question_id = :questionId LIMIT 1")
  suspend fun getIncorrectRecord(questionId: String): IncorrectQuestionEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertIncorrectRecord(record: IncorrectQuestionEntity)

  @Query("UPDATE incorrect_questions SET is_resolved = :resolved WHERE question_id = :questionId")
  suspend fun setIncorrectResolved(questionId: String, resolved: Boolean)

  @Query("DELETE FROM incorrect_questions WHERE question_id = :questionId")
  suspend fun deleteIncorrectRecord(questionId: String)

  @Transaction
  @Query(
    """
    SELECT q.* FROM questions q
    INNER JOIN incorrect_questions iq ON iq.question_id = q.id
    WHERE (:includeResolved = 1 OR iq.is_resolved = 0)
    ORDER BY iq.is_resolved ASC, iq.last_wrong_at DESC
    """
  )
  fun observeIncorrectQuestions(includeResolved: Boolean): Flow<List<QuestionWithState>>
}

@Dao
interface QuizDao {
  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSession(session: QuizSessionEntity)

  @Update
  suspend fun updateSession(session: QuizSessionEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertAttempts(attempts: List<QuizAttemptEntity>)

  @Update
  suspend fun updateAttempt(attempt: QuizAttemptEntity)

  @Query("SELECT * FROM quiz_sessions WHERE session_id = :sessionId LIMIT 1")
  suspend fun getSessionById(sessionId: String): QuizSessionEntity?

  @Query("SELECT * FROM quiz_sessions WHERE session_id = :sessionId LIMIT 1")
  fun observeSessionById(sessionId: String): Flow<QuizSessionEntity?>

  @Query("SELECT * FROM quiz_attempts WHERE session_id = :sessionId ORDER BY question_order ASC")
  suspend fun getAttemptsForSession(sessionId: String): List<QuizAttemptEntity>

  @Transaction
  @Query("SELECT * FROM quiz_attempts WHERE session_id = :sessionId ORDER BY question_order ASC")
  fun observeAttemptsWithQuestions(sessionId: String): Flow<List<AttemptWithQuestion>>

  @Query("SELECT * FROM quiz_sessions ORDER BY started_at DESC LIMIT :limit")
  fun observeRecentSessions(limit: Int): Flow<List<QuizSessionEntity>>

  @Query("SELECT * FROM quiz_sessions WHERE is_completed = 0 ORDER BY started_at DESC")
  fun observeIncompleteSessions(): Flow<List<QuizSessionEntity>>

  @Query("DELETE FROM quiz_sessions WHERE session_id = :sessionId")
  suspend fun deleteSession(sessionId: String)
}

@Dao
interface AnalyticsDao {
  @Query(
    """
    SELECT
      (SELECT COUNT(*) FROM questions) AS total_questions,
      (SELECT COUNT(*) FROM questions WHERE is_bundled = 1) AS bundled_questions,
      (SELECT COUNT(*) FROM questions WHERE is_bundled = 0) AS imported_questions,
      (SELECT COUNT(DISTINCT question_id) FROM quiz_attempts WHERE is_correct IS NOT NULL) AS attempted_unique,
      (SELECT COUNT(DISTINCT question_id) FROM quiz_attempts WHERE is_correct = 1) AS correct_unique,
      (SELECT COUNT(*) FROM quiz_attempts WHERE is_correct IS NOT NULL) AS total_attempts,
      (SELECT COUNT(*) FROM quiz_attempts WHERE is_correct = 1) AS total_correct_attempts,
      (SELECT COUNT(*) FROM bookmarks) AS bookmark_count,
      (SELECT COUNT(*) FROM incorrect_questions WHERE is_resolved = 0) AS unresolved_incorrect_count,
      (SELECT COUNT(*) FROM quiz_sessions WHERE is_completed = 1 AND mode != 'TIMED_EXAM') AS completed_practice_count,
      (SELECT COUNT(*) FROM quiz_sessions WHERE is_completed = 1 AND mode = 'TIMED_EXAM') AS completed_exam_count,
      COALESCE((SELECT AVG(score_percent) FROM quiz_sessions WHERE is_completed = 1 AND mode = 'TIMED_EXAM'), 0.0) AS avg_exam_score,
      COALESCE((SELECT MAX(score_percent) FROM quiz_sessions WHERE is_completed = 1 AND mode = 'TIMED_EXAM'), 0.0) AS best_exam_score
    """
  )
  fun observeOverallStats(): Flow<OverallStatsRow>

  @Query(
    """
    SELECT
      s.name AS subject_name,
      COUNT(DISTINCT q.id) AS total_questions,
      COUNT(DISTINCT CASE WHEN qa.is_correct IS NOT NULL THEN q.id END) AS attempted_unique,
      COUNT(CASE WHEN qa.is_correct IS NOT NULL THEN 1 END) AS total_attempts,
      COUNT(CASE WHEN qa.is_correct = 1 THEN 1 END) AS correct_attempts,
      COUNT(DISTINCT CASE WHEN iq.question_id IS NOT NULL AND iq.is_resolved = 0 THEN q.id END) AS unresolved_incorrect
    FROM subjects s
    LEFT JOIN questions q ON q.subject_name = s.name
    LEFT JOIN quiz_attempts qa ON qa.question_id = q.id
    LEFT JOIN incorrect_questions iq ON iq.question_id = q.id
    GROUP BY s.name
    ORDER BY s.sort_order ASC, s.name ASC
    """
  )
  fun observeSubjectAnalytics(): Flow<List<SubjectAnalyticsRow>>

  @Query(
    """
    SELECT
      q.subject_name AS subject_name,
      q.chapter_name AS chapter_name,
      COUNT(DISTINCT q.id) AS total_questions,
      COUNT(CASE WHEN qa.is_correct IS NOT NULL THEN 1 END) AS total_attempts,
      COUNT(CASE WHEN qa.is_correct = 1 THEN 1 END) AS correct_attempts
    FROM questions q
    LEFT JOIN quiz_attempts qa ON qa.question_id = q.id
    GROUP BY q.subject_name, q.chapter_name
    ORDER BY q.subject_name ASC, total_questions DESC, q.chapter_name ASC
    """
  )
  fun observeChapterAnalytics(): Flow<List<ChapterAnalyticsRow>>

  @Query("SELECT * FROM daily_practice_activity ORDER BY date_iso DESC LIMIT :limitDays")
  fun observeRecentDailyPractice(limitDays: Int): Flow<List<DailyPracticeEntity>>

  @Query("SELECT * FROM daily_practice_activity WHERE questions_answered > 0 ORDER BY date_iso DESC")
  fun observeActivePracticeDays(): Flow<List<DailyPracticeEntity>>

  @Query("SELECT * FROM daily_practice_activity WHERE date_iso = :dateIso LIMIT 1")
  suspend fun getDailyPractice(dateIso: String): DailyPracticeEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertDailyPractice(entity: DailyPracticeEntity)
}

@Dao
interface MetadataDao {
  @Query("SELECT meta_value FROM database_metadata WHERE meta_key = :key LIMIT 1")
  suspend fun getValue(key: String): String?

  @Query("SELECT * FROM database_metadata ORDER BY meta_key ASC")
  suspend fun getAll(): List<DatabaseMetadataEntity>

  @Query("SELECT * FROM database_metadata ORDER BY meta_key ASC")
  fun observeAll(): Flow<List<DatabaseMetadataEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(items: List<DatabaseMetadataEntity>)
}

@Dao
interface BackupRestoreDao {
  @Query("SELECT * FROM subjects WHERE is_bundled = 0")
  suspend fun getCustomSubjects(): List<SubjectEntity>

  @Query("SELECT * FROM questions WHERE is_bundled = 0")
  suspend fun getCustomQuestions(): List<QuestionEntity>

  @Query("SELECT qo.* FROM question_options qo INNER JOIN questions q ON q.id = qo.question_id WHERE q.is_bundled = 0")
  suspend fun getCustomOptions(): List<QuestionOptionEntity>

  @Query("SELECT * FROM bookmarks")
  suspend fun getAllBookmarks(): List<BookmarkEntity>

  @Query("SELECT * FROM incorrect_questions")
  suspend fun getAllIncorrect(): List<IncorrectQuestionEntity>

  @Query("SELECT * FROM quiz_sessions")
  suspend fun getAllSessions(): List<QuizSessionEntity>

  @Query("SELECT * FROM quiz_attempts")
  suspend fun getAllAttempts(): List<QuizAttemptEntity>

  @Query("SELECT * FROM daily_practice_activity")
  suspend fun getAllDailyPractice(): List<DailyPracticeEntity>

  @Query("DELETE FROM quiz_attempts")
  suspend fun clearAttempts()

  @Query("DELETE FROM quiz_sessions")
  suspend fun clearSessions()

  @Query("DELETE FROM incorrect_questions")
  suspend fun clearIncorrect()

  @Query("DELETE FROM bookmarks")
  suspend fun clearBookmarks()

  @Query("DELETE FROM daily_practice_activity")
  suspend fun clearDailyPractice()

  @Query("DELETE FROM questions WHERE is_bundled = 0")
  suspend fun clearCustomQuestions()

  @Query("DELETE FROM subjects WHERE is_bundled = 0")
  suspend fun clearCustomSubjects()

  @Query("DELETE FROM subjects")
  suspend fun clearAllSubjects()

  @Query("DELETE FROM database_metadata")
  suspend fun clearAllMetadata()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSubjects(subjects: List<SubjectEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertQuestions(questions: List<QuestionEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertOptions(options: List<QuestionOptionEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBookmarks(bookmarks: List<BookmarkEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertIncorrect(records: List<IncorrectQuestionEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSessions(sessions: List<QuizSessionEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertAttempts(attempts: List<QuizAttemptEntity>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertDailyPractice(days: List<DailyPracticeEntity>)
}
