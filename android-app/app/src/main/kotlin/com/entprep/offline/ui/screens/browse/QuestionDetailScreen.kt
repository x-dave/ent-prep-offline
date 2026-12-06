package com.entprep.offline.ui.screens.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.entprep.offline.data.repository.EntRepository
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
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuestionDetailScreen(
  repository: EntRepository,
  questionId: String,
  filterSubject: String = "ALL",
  filterChapter: String = "ALL",
  onBack: () -> Unit,
  onNavigateToQuestion: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current

  val questionState by remember(questionId) {
    repository.observeQuestionWithState(questionId)
  }.collectAsState(initial = null)

  val siblingRows by remember(filterSubject, filterChapter) {
    repository.observeFilteredQuestions(
      subject = filterSubject,
      chapter = filterChapter,
      sourceTag = "ALL",
      bookmarkedOnly = false,
      incorrectOnly = false,
      keyCorrectedOnly = false,
      unattemptedOnly = false,
      searchQuery = "",
    )
  }.collectAsState(initial = emptyList())

  val siblingIds = remember(siblingRows) { siblingRows.map { it.question.id } }
  val currentPos = siblingIds.indexOf(questionId)

  var selectedIndices by remember(questionId) { mutableStateOf<List<Int>>(emptyList()) }
  var isRevealed by remember(questionId) { mutableStateOf(false) }
  var checkedResult by remember(questionId) { mutableStateOf<Boolean?>(null) }
  var noteText by remember(questionId) { mutableStateOf("") }
  var noteSavedMessage by remember(questionId) { mutableStateOf<String?>(null) }

  LaunchedEffect(questionState?.bookmark?.note) {
    val existingNote = questionState?.bookmark?.note.orEmpty()
    if (noteText.isEmpty() && existingNote.isNotEmpty()) {
      noteText = existingNote
    }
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
          Column {
            Text(
              text = questionId,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            if (currentPos >= 0 && siblingIds.isNotEmpty()) {
              Text(
                text = "Question ${currentPos + 1} of ${siblingIds.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        actions = {
          val isBookmarked = questionState?.bookmark != null
          BookmarkToggleButton(
            isBookmarked = isBookmarked,
            onToggle = {
              scope.launch { repository.toggleBookmark(questionId) }
            },
          )
        },
      )
    },
    bottomBar = {
      if (siblingIds.isNotEmpty() && currentPos >= 0) {
        Surface(tonalElevation = 3.dp) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              enabled = currentPos > 0,
              onClick = { onNavigateToQuestion(siblingIds[currentPos - 1]) },
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Previous")
            }
            OutlinedButton(
              enabled = currentPos < siblingIds.lastIndex,
              onClick = { onNavigateToQuestion(siblingIds[currentPos + 1]) },
            ) {
              Text("Next")
              Spacer(Modifier.width(6.dp))
              Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
            }
          }
        }
      }
    },
  ) { innerPadding ->
    val state = questionState
    if (state == null) {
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

    val q = state.question
    val options = remember(q.id, q.optionsJson) { q.parseOptions() }
    val correctIndices = remember(q.id, q.correctIndicesJson) { q.parseCorrectIndices() }
    val pdfStarredIndices = remember(q.id, q.pdfStarredIndicesJson) { q.parsePdfStarredIndices() }
    val sourceTags = remember(q.id, q.sourceTagsJson) { q.parseSourceTags() }

    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Metadata & Status Row
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        SubjectBadge(q.subjectName)
        PillTag(text = q.chapterName)
        if (!q.isSingleSelect) {
          PillTag(
            text = "Multi-Select (${correctIndices.size} answers)",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
          )
        }
        if (q.keyCorrected) {
          PillTag(
            text = "Key Corrected",
            containerColor = semantic.warningContainer,
            contentColor = semantic.warning,
            icon = Icons.Filled.Verified,
          )
        }
        val wrongRec = state.incorrectRecord
        if (wrongRec != null && !wrongRec.isResolved) {
          PillTag(
            text = "Missed x${wrongRec.wrongCount}",
            containerColor = semantic.wrongContainer,
            contentColor = semantic.wrong,
            icon = Icons.Filled.Error,
          )
        }
      }

      // Stem
      Text(
        text = q.stem,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )

      // Options
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { idx, optText ->
          val letter = ('a'.code + idx).toChar().toString()
          val isSelected = idx in selectedIndices
          val isCorrectOpt = idx in correctIndices
          val visualState = when {
            !isRevealed && isSelected -> OptionVisualState.SELECTED_UNGRADED
            !isRevealed -> OptionVisualState.UNSELECTED
            isSelected && isCorrectOpt -> OptionVisualState.CORRECT_SELECTED
            !isSelected && isCorrectOpt -> OptionVisualState.CORRECT_MISSED
            isSelected && !isCorrectOpt -> OptionVisualState.WRONG_SELECTED
            else -> OptionVisualState.UNSELECTED
          }
          McqOptionCard(
            letter = letter,
            text = optText,
            isSingleSelect = q.isSingleSelect,
            isSelected = isSelected,
            visualState = visualState,
            enabled = !isRevealed,
            onClick = {
              selectedIndices = if (q.isSingleSelect) {
                listOf(idx)
              } else {
                if (idx in selectedIndices) selectedIndices - idx else selectedIndices + idx
              }
            },
          )
        }
      }

      // Study Check & Reveal Actions
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (!isRevealed) {
          Button(
            onClick = {
              val isCorrect = selectedIndices.sorted() == correctIndices.sorted()
              checkedResult = isCorrect
              isRevealed = true
              scope.launch {
                repository.recordQuickStudyCheck(q.id, selectedIndices, isCorrect)
              }
            },
            enabled = selectedIndices.isNotEmpty(),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Check Answer")
          }
          OutlinedButton(
            onClick = {
              isRevealed = true
              checkedResult = null
            },
          ) {
            Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reveal")
          }
        } else {
          OutlinedButton(
            onClick = {
              selectedIndices = emptyList()
              isRevealed = false
              checkedResult = null
            },
          ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Try Again")
          }
          TextButton(
            onClick = { isRevealed = false },
          ) {
            Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Hide Explanation")
          }
        }
      }

      // Feedback banner when checked
      checkedResult?.let { isCorrect ->
        Surface(
          color = if (isCorrect) semantic.correctContainer else semantic.wrongContainer,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, if (isCorrect) semantic.correct else semantic.wrong),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = if (isCorrect) Icons.Filled.CheckCircle else Icons.Filled.Error,
              contentDescription = null,
              tint = if (isCorrect) semantic.correct else semantic.wrong,
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = if (isCorrect) {
                "Correct! Logged to your offline study progress."
              } else {
                "Incorrect — added to your Incorrect Questions review bank."
              },
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      // Explanation Card
      if (isRevealed) {
        val correctSummary = correctIndices.joinToString(", ") { i ->
          val letter = ('a'.code + i).toChar()
          val text = options.getOrNull(i).orEmpty()
          "$letter) $text"
        }
        val pdfSummary = if (pdfStarredIndices.isEmpty()) {
          "None marked in PDF"
        } else {
          pdfStarredIndices.joinToString(", ") { i ->
            val letter = ('a'.code + i).toChar()
            val text = options.getOrNull(i).orEmpty()
            "$letter) $text"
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

      HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

      // Personal Study Note Editor (Stored locally in Room BookmarkEntity)
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Personal Study Note (Stored Locally)",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
            )
            if (state.incorrectRecord != null && !state.incorrectRecord.isResolved) {
              TextButton(
                onClick = { scope.launch { repository.setIncorrectResolved(q.id, true) } },
              ) {
                Text("Mark Mastered")
              }
            }
          }
          Spacer(Modifier.height(6.dp))
          OutlinedTextField(
            value = noteText,
            onValueChange = {
              noteText = it
              noteSavedMessage = null
            },
            placeholder = { Text("Add high-yield notes, mnemonics, or page references...") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
          )
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = noteSavedMessage ?: if (state.bookmark != null) "Bookmarked in SQLite" else "Saving a note auto-bookmarks",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
              onClick = {
                scope.launch {
                  repository.updateBookmarkNote(q.id, noteText)
                  noteSavedMessage = "Note saved locally"
                }
              },
            ) {
              Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Save Note")
            }
          }
        }
      }

      Spacer(Modifier.height(16.dp))
    }
  }
}
