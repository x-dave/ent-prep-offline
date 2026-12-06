package com.entprep.offline.ui.screens.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.data.repository.EntRepository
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
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ActiveQuizScreen(
  repository: EntRepository,
  sessionId: String,
  onExitToHub: () -> Unit,
  onSessionCompleted: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current

  val session by remember(sessionId) { repository.observeSession(sessionId) }.collectAsState(initial = null)
  val attempts by remember(sessionId) { repository.observeSessionAttempts(sessionId) }.collectAsState(initial = emptyList())
  val settings by repository.settingsFlow.collectAsState(initial = AppSettings())

  var currentIndex by rememberSaveable(sessionId) { mutableIntStateOf(0) }
  var elapsedSeconds by rememberSaveable(sessionId) { mutableIntStateOf(0) }
  var timerInitialized by remember(sessionId) { mutableStateOf(false) }
  var showNavigatorSheet by remember { mutableStateOf(false) }
  var showSubmitDialog by remember { mutableStateOf(false) }
  var isSubmitting by remember { mutableStateOf(false) }

  // Pending selection map for multi-select or deferred check in Practice mode
  var pendingSelections by remember(sessionId) { mutableStateOf<Map<Long, List<Int>>>(emptyMap()) }

  // If session is already completed, redirect cleanly to review
  LaunchedEffect(session?.isCompleted) {
    if (session?.isCompleted == true) {
      onSessionCompleted(sessionId)
    }
  }

  // Initialize elapsed timer from persisted session state
  LaunchedEffect(session?.elapsedSeconds) {
    val sess = session
    if (sess != null && !timerInitialized) {
      elapsedSeconds = sess.elapsedSeconds
      timerInitialized = true
    }
  }

  // 1-second offline clock ticker & Timed Exam auto-submit
  LaunchedEffect(sessionId, session?.isCompleted, session?.timeLimitSeconds) {
    val sess = session ?: return@LaunchedEffect
    if (sess.isCompleted) return@LaunchedEffect

    while (true) {
      delay(1000L)
      elapsedSeconds += 1
      if (elapsedSeconds % 5 == 0) {
        repository.updateSessionElapsed(sessionId, elapsedSeconds)
      }
      val limit = sess.timeLimitSeconds
      if (limit != null && elapsedSeconds >= limit && !isSubmitting) {
        isSubmitting = true
        repository.submitAndCompleteSession(sessionId, elapsedSeconds)
        onSessionCompleted(sessionId)
        break
      }
    }
  }

  DisposableEffect(sessionId) {
    onDispose {
      scope.launch {
        repository.updateSessionElapsed(sessionId, elapsedSeconds)
      }
    }
  }

  val sess = session
  if (sess == null || attempts.isEmpty()) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      CircularProgressIndicator()
    }
    return
  }

  val safeIndex = currentIndex.coerceIn(0, attempts.lastIndex)
  val currentItem = attempts[safeIndex]
  val att = currentItem.attempt
  val qState = currentItem.questionWithState
  val q = qState.question

  val isTimedExam = sess.mode == QuizMode.TIMED_EXAM.dbValue
  val timeLimit = sess.timeLimitSeconds
  val remainingSeconds = if (isTimedExam && timeLimit != null) (timeLimit - elapsedSeconds).coerceAtLeast(0) else null
  val isLowTime = remainingSeconds != null && remainingSeconds <= 60

  val options = remember(q.id, q.optionsJson) { q.parseOptions() }
  val correctIndices = remember(q.id, q.correctIndicesJson) { q.parseCorrectIndices() }
  val pdfStarredIndices = remember(q.id, q.pdfStarredIndicesJson) { q.parsePdfStarredIndices() }
  val sourceTags = remember(q.id, q.sourceTagsJson) { q.parseSourceTags() }

  val displayedOrder = remember(att.attemptId, att.displayedOrderJson, options.size) {
    val decoded = repository.decodeIntList(att.displayedOrderJson)
    if (decoded.size == options.size) decoded else options.indices.toList()
  }

  val committedSelection = remember(att.selectedIndicesJson) {
    repository.decodeIntList(att.selectedIndicesJson)
  }
  val activeSelection = pendingSelections[att.attemptId] ?: committedSelection
  val isGraded = !isTimedExam && att.isCorrect != null

  fun finishQuizNow() {
    if (isSubmitting) return
    isSubmitting = true
    scope.launch {
      // Commit any pending practice selections before finalizing
      pendingSelections.forEach { (aId, sel) ->
        if (sel.isNotEmpty()) {
          repository.recordAttemptSelection(
            sessionId = sessionId,
            attemptId = aId,
            selectedOriginalIndices = sel,
            gradeImmediately = !isTimedExam,
          )
        }
      }
      repository.submitAndCompleteSession(sessionId, elapsedSeconds)
      onSessionCompleted(sessionId)
    }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(
            onClick = {
              scope.launch {
                repository.updateSessionElapsed(sessionId, elapsedSeconds)
                onExitToHub()
              }
            },
          ) {
            Icon(Icons.Filled.Close, contentDescription = "Save & Exit")
          }
        },
        title = {
          Column {
            Text(
              text = "${safeIndex + 1} / ${attempts.size}",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = if (isTimedExam) "Timed Exam" else "Practice",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        actions = {
          // Clock Pill
          Surface(
            color = if (isLowTime) semantic.wrongContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Filled.Timer,
                contentDescription = null,
                tint = if (isLowTime) semantic.wrong else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = formatDurationSeconds(remainingSeconds ?: elapsedSeconds),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (isLowTime) semantic.wrong else MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          IconButton(
            onClick = { scope.launch { repository.toggleAttemptFlag(sessionId, att.attemptId) } },
          ) {
            Icon(
              imageVector = if (att.isFlagged) Icons.Filled.Flag else Icons.Outlined.Flag,
              contentDescription = "Flag question",
              tint = if (att.isFlagged) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          BookmarkToggleButton(
            isBookmarked = qState.bookmark != null,
            onToggle = { scope.launch { repository.toggleBookmark(q.id) } },
          )

          IconButton(onClick = { showNavigatorSheet = true }) {
            Icon(Icons.Filled.GridView, contentDescription = "Question Navigator")
          }
        },
      )
    },
    bottomBar = {
      Surface(tonalElevation = 4.dp) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedButton(
            onClick = { if (safeIndex > 0) currentIndex = safeIndex - 1 },
            enabled = safeIndex > 0,
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Prev")
          }

          TextButton(
            onClick = { showSubmitDialog = true },
            modifier = Modifier.weight(1f),
          ) {
            Text(
              text = if (isTimedExam) "Submit Exam" else "Finish Quiz",
              fontWeight = FontWeight.Bold,
            )
          }

          Button(
            onClick = {
              if (safeIndex < attempts.lastIndex) {
                currentIndex = safeIndex + 1
              } else {
                showSubmitDialog = true
              }
            },
          ) {
            Text(if (safeIndex < attempts.lastIndex) "Next" else "Review & Submit")
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
          }
        }
      }
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      val progress = (safeIndex + 1).toFloat() / attempts.size.toFloat()
      LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth(),
      )

      Column(
        modifier = Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SubjectBadge(q.subjectName)
          PillTag(text = q.chapterName)
          PillTag(text = q.id)
          if (!q.isSingleSelect) {
            PillTag(
              text = "Multi-Select (${correctIndices.size} answers)",
              containerColor = MaterialTheme.colorScheme.tertiaryContainer,
              contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
          }
        }

        Text(
          text = q.stem,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
        )

        // Displayed options following displayedOrderJson mapping back to original index
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          displayedOrder.forEachIndexed { displayPos, originalIdx ->
            val optText = options.getOrNull(originalIdx).orEmpty()
            val letter = ('a'.code + displayPos).toChar().toString()
            val isSelected = originalIdx in activeSelection
            val isCorrectOpt = originalIdx in correctIndices

            val visualState = when {
              isGraded && isSelected && isCorrectOpt -> OptionVisualState.CORRECT_SELECTED
              isGraded && !isSelected && isCorrectOpt -> OptionVisualState.CORRECT_MISSED
              isGraded && isSelected && !isCorrectOpt -> OptionVisualState.WRONG_SELECTED
              isSelected -> OptionVisualState.SELECTED_UNGRADED
              else -> OptionVisualState.UNSELECTED
            }

            McqOptionCard(
              letter = letter,
              text = optText,
              isSingleSelect = q.isSingleSelect,
              isSelected = isSelected,
              visualState = visualState,
              enabled = !isGraded && !isSubmitting,
              onClick = {
                val updatedSelection = if (q.isSingleSelect) {
                  listOf(originalIdx)
                } else {
                  if (originalIdx in activeSelection) activeSelection - originalIdx else activeSelection + originalIdx
                }

                if (isTimedExam) {
                  scope.launch {
                    repository.recordAttemptSelection(
                      sessionId = sessionId,
                      attemptId = att.attemptId,
                      selectedOriginalIndices = updatedSelection,
                      gradeImmediately = false,
                    )
                  }
                } else if (q.isSingleSelect && settings.instantFeedbackInPractice) {
                  pendingSelections = pendingSelections - att.attemptId
                  scope.launch {
                    repository.recordAttemptSelection(
                      sessionId = sessionId,
                      attemptId = att.attemptId,
                      selectedOriginalIndices = updatedSelection,
                      gradeImmediately = true,
                    )
                  }
                } else {
                  pendingSelections = pendingSelections + (att.attemptId to updatedSelection)
                }
              },
            )
          }
        }

        // Check Answer button for Multi-Select or when Instant Feedback is off in Practice
        if (!isTimedExam && !isGraded && (!q.isSingleSelect || !settings.instantFeedbackInPractice)) {
          Button(
            onClick = {
              val sel = activeSelection
              pendingSelections = pendingSelections - att.attemptId
              scope.launch {
                repository.recordAttemptSelection(
                  sessionId = sessionId,
                  attemptId = att.attemptId,
                  selectedOriginalIndices = sel,
                  gradeImmediately = true,
                )
              }
            },
            enabled = activeSelection.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Check Answer")
          }
        }

        // Practice mode graded feedback & rationale
        if (isGraded) {
          val wasCorrect = att.isCorrect == true
          Surface(
            color = if (wasCorrect) semantic.correctContainer else semantic.wrongContainer,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, if (wasCorrect) semantic.correct else semantic.wrong),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = if (wasCorrect) "Correct Answer!" else "Incorrect — review the clinical explanation below.",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = if (wasCorrect) semantic.correct else semantic.wrong,
              modifier = Modifier.padding(12.dp),
            )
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

        Spacer(Modifier.height(16.dp))
      }
    }
  }

  // Question Navigator Sheet
  if (showNavigatorSheet) {
    ModalBottomSheet(onDismissRequest = { showNavigatorSheet = false }) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 8.dp),
      ) {
        Text(
          text = "Question Navigator (${attempts.size})",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "Tap any number to jump directly",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
          columns = GridCells.Adaptive(minSize = 52.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          contentPadding = PaddingValues(bottom = 24.dp),
          modifier = Modifier.height(340.dp),
        ) {
          itemsIndexed(attempts, key = { _, item -> item.attempt.attemptId }) { idx, item ->
            val a = item.attempt
            val hasSel = repository.decodeIntList(a.selectedIndicesJson).isNotEmpty() ||
              !pendingSelections[a.attemptId].isNullOrEmpty()
            val bgColor = when {
              !isTimedExam && a.isCorrect == true -> semantic.correctContainer
              !isTimedExam && a.isCorrect == false -> semantic.wrongContainer
              hasSel -> MaterialTheme.colorScheme.primaryContainer
              else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val textColor = when {
              !isTimedExam && a.isCorrect == true -> semantic.correct
              !isTimedExam && a.isCorrect == false -> semantic.wrong
              hasSel -> MaterialTheme.colorScheme.onPrimaryContainer
              else -> MaterialTheme.colorScheme.onSurface
            }
            val borderColor: Color = when {
              idx == safeIndex -> MaterialTheme.colorScheme.primary
              a.isFlagged -> semantic.warning
              else -> Color.Transparent
            }

            Box(
              modifier = Modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(bgColor)
                .clickable {
                  currentIndex = idx
                  showNavigatorSheet = false
                },
              contentAlignment = Alignment.Center,
            ) {
              Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Transparent,
                shape = RoundedCornerShape(10.dp),
                border = if (borderColor != Color.Transparent) {
                  BorderStroke(if (idx == safeIndex) 2.5.dp else 1.5.dp, borderColor)
                } else {
                  null
                },
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = "${idx + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                  )
                  if (a.isFlagged) {
                    Icon(
                      imageVector = Icons.Filled.Flag,
                      contentDescription = "Flagged",
                      tint = semantic.warning,
                      modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(11.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  // Submit Confirmation Dialog
  if (showSubmitDialog) {
    val answeredNow = attempts.count {
      repository.decodeIntList(it.attempt.selectedIndicesJson).isNotEmpty() ||
        !pendingSelections[it.attempt.attemptId].isNullOrEmpty()
    }
    val unansweredNow = attempts.size - answeredNow
    val flaggedNow = attempts.count { it.attempt.isFlagged }

    AlertDialog(
      onDismissRequest = { showSubmitDialog = false },
      title = {
        Text(if (isTimedExam) "Submit Timed Examination?" else "Complete Practice Session?")
      },
      text = {
        Text(
          buildString {
            append("Answered: $answeredNow / ${attempts.size}\n")
            if (unansweredNow > 0) append("Unanswered: $unansweredNow\n")
            if (flaggedNow > 0) append("Flagged for review: $flaggedNow\n")
            append("\nAll scores and explanations are graded and stored locally.")
          }
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showSubmitDialog = false
            finishQuizNow()
          },
          enabled = !isSubmitting,
        ) {
          Text("Submit & View Results")
        }
      },
      dismissButton = {
        TextButton(onClick = { showSubmitDialog = false }) {
          Text("Continue")
        }
      },
    )
  }
}
