package com.entprep.offline.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.entity.QuestionEntity
import com.entprep.offline.data.local.entity.QuestionOptionEntity
import com.entprep.offline.data.local.entity.SubjectEntity
import com.entprep.offline.data.local.model.ImportBankEnvelopeJson
import com.entprep.offline.data.local.model.ImportQuestionJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

data class ImportBankSummary(
  val fileName: String,
  val importedCount: Int,
  val skippedDuplicates: Int,
  val subjectsAdded: List<String>,
  val totalQuestionsNow: Int,
)

class JsonBankImporter(
  private val context: Context,
  private val database: EntDatabase,
) {
  private val json = Json { ignoreUnknownKeys = true }

  suspend fun importFromUri(uri: Uri): ImportBankSummary = withContext(Dispatchers.IO) {
    val fileName = resolveFileName(uri)
    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
      ?: error("Unable to open selected JSON file")
    importFromJsonString(raw, fileName)
  }

  suspend fun importFromJsonString(rawJson: String, sourceLabel: String = "custom.json"): ImportBankSummary =
    withContext(Dispatchers.IO) {
      val trimmed = rawJson.trim()
      require(trimmed.isNotEmpty()) { "Selected JSON file is empty." }

      var defaultSubject = "Custom ENT"
      var defaultDescription = "Locally imported MCQ bank ($sourceLabel)"
      var defaultChapter = "General"

      val items: List<ImportQuestionJson> = if (trimmed.startsWith("[")) {
        json.decodeFromString<List<ImportQuestionJson>>(trimmed)
      } else {
        val env = json.decodeFromString<ImportBankEnvelopeJson>(trimmed)
        env.subject?.takeIf { it.isNotBlank() }?.let { defaultSubject = it.trim() }
        env.description?.takeIf { it.isNotBlank() }?.let { defaultDescription = it.trim() }
        env.chapter?.takeIf { it.isNotBlank() }?.let { defaultChapter = it.trim() }
        env.questions
      }

      require(items.isNotEmpty()) { "JSON contains 0 questions." }

      val nowMs = System.currentTimeMillis()
      val existingSubjects = database.subjectDao().getAllSubjects().associateBy { it.name }.toMutableMap()
      var nextSubjectOrder = (existingSubjects.values.maxOfOrNull { it.sortOrder } ?: 3) + 1
      val sortCounters = mutableMapOf<String, Int>()
      val newSubjects = mutableListOf<SubjectEntity>()
      val newQuestions = mutableListOf<QuestionEntity>()
      val newOptions = mutableListOf<QuestionOptionEntity>()
      var skipped = 0

      // Pre-check candidate IDs if explicitly provided
      val candidateIds = items.mapNotNull { it.id?.trim()?.takeIf(String::isNotEmpty) }
      val alreadyInDb = if (candidateIds.isEmpty()) {
        emptySet()
      } else {
        candidateIds.chunked(400).flatMap { database.questionDao().findExistingIds(it) }.toSet()
      }
      val seenInBatch = HashSet<String>()

      for ((idx, item) in items.withIndex()) {
        val stem = item.stem.trim()
        require(stem.isNotEmpty()) { "Question at index $idx has an empty stem." }
        require(item.options.size >= 2) { "Question '${stem.take(40)}' must have at least 2 options." }

        val indices = when {
          !item.correctIndices.isNullOrEmpty() -> item.correctIndices.distinct().sorted()
          item.correctIndex != null -> listOf(item.correctIndex)
          else -> error("Question '${stem.take(40)}' is missing correct_indices or correctIndex.")
        }
        require(indices.all { it in item.options.indices }) {
          "Question '${stem.take(40)}' has out-of-bounds correct index $indices."
        }

        val subjectName = (item.subject ?: item.section ?: defaultSubject).trim().ifEmpty { defaultSubject }
        val chapterName = item.chapter?.trim()?.takeIf { it.isNotEmpty() } ?: defaultChapter

        val rawId = item.id?.trim()?.takeIf { it.isNotEmpty() }
          ?: "IMP-${subjectName.uppercase().replace(Regex("[^A-Z0-9]"), "").take(6)}-${UUID.randomUUID().toString().take(8).uppercase()}"

        if (rawId in alreadyInDb || rawId in seenInBatch) {
          skipped++
          continue
        }
        seenInBatch.add(rawId)

        if (subjectName !in existingSubjects) {
          val sub = SubjectEntity(
            name = subjectName,
            description = if (subjectName == defaultSubject) defaultDescription else "Locally imported subject ($subjectName)",
            sortOrder = nextSubjectOrder++,
            isBundled = false,
            createdAt = nowMs,
          )
          existingSubjects[subjectName] = sub
          newSubjects.add(sub)
        }

        val currentMaxSort = sortCounters.getOrPut(subjectName) {
          database.questionDao().getMaxSortIndexForSubject(subjectName)
        } + 1
        sortCounters[subjectName] = currentMaxSort

        val tags = (item.sourceTags ?: item.sourceTagsSnake ?: emptyList())
          .map { it.trim() }
          .filter { it.isNotEmpty() }
        val shuffle = item.shuffleAnswers ?: item.shuffleanswers ?: true
        val explanation = item.explanation.trim().ifEmpty {
          "Correct answer: ${indices.joinToString(", ") { i -> item.options[i] }}"
        }

        newQuestions.add(
          QuestionEntity(
            id = rawId,
            subjectName = subjectName,
            chapterName = chapterName,
            origNum = item.origNum?.trim()?.takeIf { it.isNotEmpty() } ?: "${idx + 1}",
            page = 0,
            title = "$rawId — ${stem.take(70)}",
            stem = stem,
            optionsJson = json.encodeToString(item.options),
            correctIndicesJson = json.encodeToString(indices),
            pdfStarredIndicesJson = json.encodeToString(indices),
            keyCorrected = false,
            isSingleSelect = indices.size == 1,
            shuffleAnswers = shuffle,
            explanation = explanation,
            generalFeedbackHtml = "<p>$explanation</p>",
            sourceTagsJson = json.encodeToString(tags),
            tagsJson = json.encodeToString((listOf(subjectName) + tags).distinct()),
            sourceBank = "imported:$sourceLabel",
            isBundled = false,
            sortIndex = currentMaxSort,
            createdAt = nowMs,
          )
        )

        val corrSet = indices.toSet()
        item.options.forEachIndexed { oi, oText ->
          newOptions.add(
            QuestionOptionEntity(
              questionId = rawId,
              optionIndex = oi,
              optionText = oText.trim(),
              isCorrect = oi in corrSet,
            )
          )
        }
      }

      database.withTransaction {
        if (newSubjects.isNotEmpty()) {
          database.subjectDao().upsertSubjects(newSubjects)
        }
        if (newQuestions.isNotEmpty()) {
          database.questionDao().insertQuestions(newQuestions)
          database.questionDao().insertOptions(newOptions)
        }
      }

      val totalNow = database.questionDao().getTotalCount()
      ImportBankSummary(
        fileName = sourceLabel,
        importedCount = newQuestions.size,
        skippedDuplicates = skipped,
        subjectsAdded = newSubjects.map { it.name },
        totalQuestionsNow = totalNow,
      )
    }

  private fun resolveFileName(uri: Uri): String {
    if (uri.scheme == "content") {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
          val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) return c.getString(idx)
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "imported_bank.json"
  }
}
