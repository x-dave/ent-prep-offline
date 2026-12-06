package com.entprep.offline.ui.screens.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.data.local.entity.QuizSessionEntity
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.QuizConfig
import com.entprep.offline.data.repository.QuizMode
import com.entprep.offline.ui.components.EmptyStateBox
import com.entprep.offline.ui.components.PillTag
import com.entprep.offline.ui.components.formatDurationSeconds
import com.entprep.offline.ui.components.formatTimestampShort
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.launch

@Composable
fun QuizHubScreen(
  repository: EntRepository,
  onOpenSetup: (mode: String, subject: String, filter: String) -> Unit,
  onOpenActiveSession: (String) -> Unit,
  onOpenSessionReview: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current
  val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
  val overallStats by repository.observeOverallStats().collectAsState(initial = null)
  val incompleteSessions by repository.observeIncompleteSessions().collectAsState(initial = emptyList())
  val recentSessions by repository.observeRecentSessions(30).collectAsState(initial = emptyList())
  var launchError by remember { mutableStateOf<String?>(null) }

  fun launchPreset(config: QuizConfig) {
    launchError = null
    scope.launch {
      runCatching { repository.startQuizSession(config) }
        .onSuccess { sessionId -> onOpenActiveSession(sessionId) }
        .onFailure { err -> launchError = err.message ?: "Unable to start session." }
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Column {
        Text(
          text = "Offline Quiz & Exam Studio",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "Unlimited practice & timed examinations using local SQLite storage",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    launchError?.let { msg ->
      item {
        Surface(
          color = semantic.wrongContainer,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = msg,
            color = semantic.wrong,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
          )
        }
      }
    }

    // Resume active sessions
    if (incompleteSessions.isNotEmpty()) {
      item {
        Card(
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "In Progress (${incompleteSessions.size})",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            incompleteSessions.forEach { sess ->
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onOpenActiveSession(sess.sessionId) },
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = sess.title,
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${sess.answeredCount}/${sess.totalQuestions} answered • ${formatDurationSeconds(sess.elapsedSeconds)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  FilledTonalButton(onClick = { onOpenActiveSession(sess.sessionId) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Resume")
                  }
                }
              }
            }
          }
        }
      }
    }

    // Two primary Builder cards
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        ModeLaunchCard(
          icon = Icons.Filled.Quiz,
          title = "Practice Quiz",
          subtitle = "Instant answers & clinical rationales",
          buttonLabel = "Configure",
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          onClick = { onOpenSetup("PRACTICE", "ALL", "ALL") },
          modifier = Modifier.weight(1f),
        )
        ModeLaunchCard(
          icon = Icons.Filled.Timer,
          title = "Timed Exam",
          subtitle = "Countdown clock & score sheet",
          buttonLabel = "Configure",
          containerColor = MaterialTheme.colorScheme.secondaryContainer,
          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
          onClick = { onOpenSetup("TIMED_EXAM", "ALL", "ALL") },
          modifier = Modifier.weight(1f),
        )
      }
    }

    // 1-Tap Quick Launch Presets
    item {
      Text(
        text = "Quick Offline Presets",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
    }

    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickPresetRow(
          icon = Icons.Filled.Bolt,
          title = "Quick 15 Practice Mix",
          subtitle = "15 randomized MCQs across Ear, Nose & Throat",
          onClick = {
            launchPreset(
              QuizConfig(
                mode = QuizMode.PRACTICE,
                title = "Quick 15 Practice Mix",
                questionCount = 15,
                randomizeOrder = true,
                shuffleOptions = settings.shuffleOptionsInQuiz,
              )
            )
          },
        )
        QuickPresetRow(
          icon = Icons.Filled.Timer,
          title = "Full ENT Timed Mock (${settings.defaultExamQuestionCount} Q / ${settings.defaultExamDurationMinutes} min)",
          subtitle = "Uses your default Timed Exam preferences from Settings",
          onClick = {
            launchPreset(
              QuizConfig(
                mode = QuizMode.TIMED_EXAM,
                title = "ENT Mock Examination (${settings.defaultExamQuestionCount}Q)",
                questionCount = settings.defaultExamQuestionCount,
                randomizeOrder = true,
                shuffleOptions = settings.shuffleOptionsInQuiz,
                timeLimitSeconds = settings.defaultExamDurationMinutes * 60,
              )
            )
          },
        )
        val wrongCount = overallStats?.unresolvedIncorrectCount ?: 0
        QuickPresetRow(
          icon = Icons.Filled.ErrorOutline,
          title = "Practice Incorrect Questions ($wrongCount unresolved)",
          subtitle = "Drill questions previously answered incorrectly",
          enabled = wrongCount > 0,
          onClick = {
            launchPreset(
              QuizConfig(
                mode = QuizMode.INCORRECT_REVIEW,
                title = "Incorrect Questions Drill",
                filterMode = "INCORRECT",
                questionCount = 30,
                randomizeOrder = true,
                shuffleOptions = settings.shuffleOptionsInQuiz,
              )
            )
          },
        )
        val bookmarkCount = overallStats?.bookmarkCount ?: 0
        QuickPresetRow(
          icon = Icons.Filled.Bookmark,
          title = "Review Bookmarked Set ($bookmarkCount saved)",
          subtitle = "Practice your bookmarked high-yield MCQs",
          enabled = bookmarkCount > 0,
          onClick = {
            launchPreset(
              QuizConfig(
                mode = QuizMode.BOOKMARK_REVIEW,
                title = "Bookmarked Questions Quiz",
                filterMode = "BOOKMARKED",
                questionCount = 30,
                randomizeOrder = true,
                shuffleOptions = settings.shuffleOptionsInQuiz,
              )
            )
          },
        )
        QuickPresetRow(
          icon = Icons.Filled.Verified,
          title = "High-Yield Corrected Keys (114 MCQs)",
          subtitle = "Practice questions where PDF keys were medically corrected",
          onClick = {
            onOpenSetup("PRACTICE", "ALL", "KEY_CORRECTED")
          },
        )
      }
    }

    // Recent Sessions History
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Recent Quiz & Exam History",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "${recentSessions.size} saved",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    if (recentSessions.isEmpty()) {
      item {
        EmptyStateBox(
          icon = Icons.Filled.Tune,
          title = "No quiz sessions yet",
          subtitle = "Configure a custom practice quiz or launch a quick preset above. All attempts stay local on your device.",
        )
      }
    } else {
      items(recentSessions, key = { it.sessionId }) { session ->
        SessionHistoryCard(
          session = session,
          semanticCorrect = semantic.correct,
          semanticWrong = semantic.wrong,
          onClick = {
            if (session.isCompleted) {
              onOpenSessionReview(session.sessionId)
            } else {
              onOpenActiveSession(session.sessionId)
            }
          },
        )
      }
    }

    item {
      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
private fun ModeLaunchCard(
  icon: ImageVector,
  title: String,
  subtitle: String,
  buttonLabel: String,
  containerColor: androidx.compose.ui.graphics.Color,
  contentColor: androidx.compose.ui.graphics.Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier.clickable(onClick = onClick),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = containerColor),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = contentColor,
        modifier = Modifier.size(28.dp),
      )
      Spacer(Modifier.height(10.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = contentColor,
      )
      Spacer(Modifier.height(4.dp))
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = contentColor.copy(alpha = 0.85f),
        minLines = 2,
      )
      Spacer(Modifier.height(12.dp))
      Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
      ) {
        Text(buttonLabel)
      }
    }
  }
}

@Composable
private fun QuickPresetRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  OutlinedCard(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(enabled = enabled, onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    border = BorderStroke(
      1.dp,
      MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (enabled) 0.8f else 0.3f),
    ),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.size(22.dp),
      )
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f),
        )
      }
    }
  }
}

@Composable
fun SessionHistoryCard(
  session: QuizSessionEntity,
  semanticCorrect: androidx.compose.ui.graphics.Color,
  semanticWrong: androidx.compose.ui.graphics.Color,
  onClick: () -> Unit,
) {
  val modeLabel = when (session.mode) {
    QuizMode.TIMED_EXAM.dbValue -> "Timed Exam"
    QuizMode.INCORRECT_REVIEW.dbValue -> "Mistakes Drill"
    QuizMode.BOOKMARK_REVIEW.dbValue -> "Bookmarks Quiz"
    else -> "Practice"
  }
  val scoreColor = when {
    !session.isCompleted -> MaterialTheme.colorScheme.tertiary
    session.scorePercent >= 70f -> semanticCorrect
    else -> semanticWrong
  }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PillTag(text = modeLabel)
          Text(
            text = formatTimestampShort(session.completedAt ?: session.startedAt),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.height(6.dp))
        Text(
          text = session.title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${session.subjectFilter} • ${session.answeredCount}/${session.totalQuestions} answered • ${formatDurationSeconds(session.elapsedSeconds)}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = if (session.isCompleted) "${session.scorePercent.toInt()}%" else "Resume",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = scoreColor,
        )
        if (session.isCompleted) {
          Text(
            text = "${session.correctCount}/${session.totalQuestions}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
