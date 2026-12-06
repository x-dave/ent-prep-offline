package com.entprep.offline.ui.screens.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.model.AttemptWithQuestion
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.QuizConfig
import com.entprep.offline.data.repository.QuizMode
import com.entprep.offline.data.repository.parseCorrectIndices
import com.entprep.offline.data.repository.parseOptions
import com.entprep.offline.data.repository.parsePdfStarredIndices
import com.entprep.offline.data.repository.parseSourceTags
import com.entprep.offline.ui.components.BookmarkToggleButton
import com.entprep.offline.ui.components.ClinicalExplanationCard
import com.entprep.offline.ui.components.McqOptionCard
import com.entprep.offline.ui.components.OptionVisualState
import com.entprep.offline.ui.components.PillTag
import com.entprep.offline.ui.components.SecureScreenEffect
import com.entprep.offline.ui.components.SubjectBadge
import com.entprep.offline.ui.components.formatDurationSeconds
import com.entprep.offline.ui.components.formatTimestampShort
import com.entprep.offline.ui.theme.LocalSemanticColors
import com.entprep.offline.ui.theme.subjectAccentColor
import kotlinx.coroutines.launch

private enum class ReviewFilter(val label: String) {
  ALL("All"),
  INCORRECT("Incorrect"),
  CORRECT("Correct"),
  FLAGGED("Flagged"),
  KEY_CORRECTED("Key Corrected"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SessionReviewScreen(
  repository: EntRepository,
  sessionId: String,
  onBack: () -> Unit,
  onStartRetakeIncorrect: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current

  val session by remember(sessionId) { repository.observeSession(sessionId) }.collectAsState(initial = null)
  val attempts by remember(sessionId) { repository.observeSessionAttempts(sessionId) }.collectAsState(initial = emptyList())
  var selectedFilter by remember { mutableStateOf(ReviewFilter.ALL) }

  val filteredAttempts = remember(attempts, selectedFilter) {
    when (selectedFilter) {
      ReviewFilter.ALL -> attempts
      ReviewFilter.INCORRECT -> attempts.filter { it.attempt.isCorrect == false }
      ReviewFilter.CORRECT -> attempts.filter { it.attempt.isCorrect == true }
      ReviewFilter.FLAGGED -> attempts.filter { it.attempt.isFlagged }
      ReviewFilter.KEY_CORRECTED -> attempts.filter { it.questionWithState.question.keyCorrected }
    }
  }

  val subjectBreakdown = remember(attempts) {
    attempts
      .groupBy { it.questionWithState.question.subjectName }
      .map { (subj, list) ->
        Triple(subj, list.count { it.attempt.isCorrect == true }, list.size)
      }
      .sortedBy { it.first }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
        title = {
          Text(
            text = "Session Review",
            fontWeight = FontWeight.Bold,
          )
        },
      )
    },
  ) { innerPadding ->
    val sess = session
    if (sess == null) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator()
      }
      return@Scaffold
    }

    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // Score Header Card
      item {
        val scorePct = sess.scorePercent.toInt()
        val passed = sess.scorePercent >= 70f
        Card(
          shape = RoundedCornerShape(20.dp),
          colors = CardDefaults.cardColors(
            containerColor = if (passed) semantic.correctContainer else semantic.warningContainer,
          ),
          border = BorderStroke(1.dp, if (passed) semantic.correct else semantic.warning),
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Text(
              text = sess.title,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Bottom,
            ) {
              Column {
                Text(
                  text = "$scorePct%",
                  style = MaterialTheme.typography.displaySmall,
                  fontWeight = FontWeight.Bold,
                  color = if (passed) semantic.correct else semantic.wrong,
                )
                Text(
                  text = "${sess.correctCount} / ${sess.totalQuestions} Correct",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                )
              }
              Column(horizontalAlignment = Alignment.End) {
                Text(
                  text = "Time: ${formatDurationSeconds(sess.elapsedSeconds)}",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                )
                Text(
                  text = formatTimestampShort(sess.completedAt ?: sess.startedAt),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            if (subjectBreakdown.isNotEmpty()) {
              Spacer(Modifier.height(12.dp))
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                subjectBreakdown.forEach { (subj, corr, total) ->
                  val ratio = if (total > 0) corr.toFloat() / total.toFloat() else 0f
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                      text = subj,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.SemiBold,
                      modifier = Modifier.width(64.dp),
                    )
                    LinearProgressIndicator(
                      progress = { ratio },
                      color = subjectAccentColor(subj),
                      modifier = Modifier
                        .weight(1f)
                        .height(8.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                      text = "$corr/$total",
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Retake Incorrect CTA if mistakes exist
      val wrongCount = attempts.count { it.attempt.isCorrect == false }
      if (wrongCount > 0) {
        item {
          Button(
            onClick = {
              scope.launch {
                val id = repository.startQuizSession(
                  QuizConfig(
                    mode = QuizMode.INCORRECT_REVIEW,
                    title = "Incorrect Drill",
                    filterMode = "INCORRECT",
                    questionCount = wrongCount.coerceAtLeast(10),
                  )
                )
                onStartRetakeIncorrect(id)
              }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Drill Unresolved Incorrect Questions")
          }
        }
      }

      // Filter Chips
      item {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ReviewFilter.entries.forEach { f ->
            val count = when (f) {
              ReviewFilter.ALL -> attempts.size
              ReviewFilter.INCORRECT -> attempts.count { it.attempt.isCorrect == false }
              ReviewFilter.CORRECT -> attempts.count { it.attempt.isCorrect == true }
              ReviewFilter.FLAGGED -> attempts.count { it.attempt.isFlagged }
              ReviewFilter.KEY_CORRECTED -> attempts.count { it.questionWithState.question.keyCorrected }
            }
            FilterChip(
              selected = selectedFilter == f,
              onClick = { selectedFilter = f },
              label = { Text("${f.label} ($count)") },
            )
          }
        }
      }

      items(filteredAttempts, key = { it.attempt.attemptId }) { item ->
        ReviewAttemptCard(
          repository = repository,
          item = item,
          onToggleBookmark = { qId ->
            scope.launch { repository.toggleBookmark(qId) }
          },
        )
      }

      item {
        Spacer(Modifier.height(16.dp))
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewAttemptCard(
  repository: EntRepository,
  item: AttemptWithQuestion,
  onToggleBookmark: (String) -> Unit,
) {
  val semantic = LocalSemanticColors.current
  val att = item.attempt
  val qState = item.questionWithState
  val q = qState.question

  val options = remember(q.id, q.optionsJson) { q.parseOptions() }
  val correctIndices = remember(q.id, q.correctIndicesJson) { q.parseCorrectIndices() }
  val pdfStarredIndices = remember(q.id, q.pdfStarredIndicesJson) { q.parsePdfStarredIndices() }
  val sourceTags = remember(q.id, q.sourceTagsJson) { q.parseSourceTags() }
  val selectedIndices = remember(att.selectedIndicesJson) { repository.decodeIntList(att.selectedIndicesJson) }
  val displayedOrder = remember(att.displayedOrderJson, options.size) {
    val decoded = repository.decodeIntList(att.displayedOrderJson)
    if (decoded.size == options.size) decoded else options.indices.toList()
  }

  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FlowRow(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PillTag(text = "Q${att.questionOrder + 1}")
          SubjectBadge(q.subjectName)
          when {
            selectedIndices.isEmpty() -> PillTag(
              text = "Skipped",
              containerColor = MaterialTheme.colorScheme.surfaceVariant,
              contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
              icon = Icons.AutoMirrored.Filled.HelpOutline,
            )
            att.isCorrect == true -> PillTag(
              text = "Correct",
              containerColor = semantic.correctContainer,
              contentColor = semantic.correct,
              icon = Icons.Filled.CheckCircle,
            )
            else -> PillTag(
              text = "Incorrect",
              containerColor = semantic.wrongContainer,
              contentColor = semantic.wrong,
              icon = Icons.Filled.Error,
            )
          }
          if (att.isFlagged) {
            PillTag(
              text = "Flagged",
              containerColor = semantic.warningContainer,
              contentColor = semantic.warning,
              icon = Icons.Filled.Flag,
            )
          }
        }
        BookmarkToggleButton(
          isBookmarked = qState.bookmark != null,
          onToggle = { onToggleBookmark(q.id) },
          modifier = Modifier.size(34.dp),
        )
      }

      Text(
        text = q.stem,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )

      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        displayedOrder.forEachIndexed { displayPos, originalIdx ->
          val letter = ('a'.code + displayPos).toChar().toString()
          val isSelected = originalIdx in selectedIndices
          val isCorrectOpt = originalIdx in correctIndices
          val visualState = when {
            isSelected && isCorrectOpt -> OptionVisualState.CORRECT_SELECTED
            !isSelected && isCorrectOpt -> OptionVisualState.CORRECT_MISSED
            isSelected && !isCorrectOpt -> OptionVisualState.WRONG_SELECTED
            else -> OptionVisualState.UNSELECTED
          }
          McqOptionCard(
            letter = letter,
            text = options.getOrNull(originalIdx).orEmpty(),
            isSingleSelect = q.isSingleSelect,
            isSelected = isSelected,
            visualState = visualState,
            enabled = false,
            onClick = {},
          )
        }
      }

      val correctSummary = correctIndices.joinToString(", ") { idx ->
        val dispPos = displayedOrder.indexOf(idx).takeIf { it >= 0 } ?: idx
        "${('a'.code + dispPos).toChar()}) ${options.getOrNull(idx).orEmpty()}"
      }
      val pdfSummary = if (pdfStarredIndices.isEmpty()) {
        "None marked in PDF"
      } else {
        pdfStarredIndices.joinToString(", ") { idx ->
          val dispPos = displayedOrder.indexOf(idx).takeIf { it >= 0 } ?: idx
          "${('a'.code + dispPos).toChar()}) ${options.getOrNull(idx).orEmpty()}"
        }
      }

      ClinicalExplanationCard(
        explanation = q.explanation,
        keyCorrected = q.keyCorrected,
        correctOptionsSummary = correctSummary,
        pdfStarredSummary = pdfSummary,
        sourceTags = sourceTags,
        origNum = q.origNum,
        questionId = q.id,
        chapter = q.chapterName,
      )
    }
  }
}
