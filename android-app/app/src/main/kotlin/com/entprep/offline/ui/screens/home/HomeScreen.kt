package com.entprep.offline.ui.screens.home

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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.entprep.offline.data.local.DatabaseInitResult
import com.entprep.offline.data.local.entity.QuizSessionEntity
import com.entprep.offline.data.local.model.OverallStatsRow
import com.entprep.offline.data.local.model.SubjectSummaryRow
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.StreakSummary
import com.entprep.offline.drm.DrmGateState
import com.entprep.offline.ui.components.SubjectBadge
import com.entprep.offline.ui.theme.LocalSemanticColors
import com.entprep.offline.ui.theme.subjectAccentColor

@Composable
fun HomeScreen(
  repository: EntRepository,
  onOpenBrowseSubject: (String) -> Unit,
  onStartQuizSetup: (mode: String, subject: String, filter: String) -> Unit,
  onResumeSession: (String) -> Unit,
  onOpenBookmarks: () -> Unit,
  onOpenIncorrectBank: () -> Unit,
  onOpenVault: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val initResult by repository.initResult.collectAsStateWithLifecycle()
  val drmGateState by repository.drmManager.gateState.collectAsStateWithLifecycle()
  val subjects by repository.observeSubjectsWithStats().collectAsStateWithLifecycle(initialValue = emptyList())
  val overall by repository.observeOverallStats().collectAsStateWithLifecycle(
    initialValue = OverallStatsRow(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0f, 0f)
  )
  val streak by repository.observeStreakSummary().collectAsStateWithLifecycle(initialValue = StreakSummary())
  val incompleteSessions by repository.observeIncompleteSessions().collectAsStateWithLifecycle(initialValue = emptyList())

  val semantic = LocalSemanticColors.current

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Offline Local DB Hero Banner
    item {
      Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
      ) {
        Column(modifier = Modifier.padding(18.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Filled.OfflinePin,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = "100% Local Offline SQLite Vault",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
          Spacer(Modifier.height(6.dp))
          when (val res = initResult) {
            is DatabaseInitResult.Ready -> {
              Text(
                text = "Verified on device: ${res.totalBundledCount} bundled ENT MCQs " +
                  "(Ear ${res.earCount} • Nose ${res.noseCount} • Throat ${res.throatCount})" +
                  if (res.totalAllCount > res.totalBundledCount) " + ${res.totalAllCount - res.totalBundledCount} imported" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
            }
            is DatabaseInitResult.VerificationFailed -> {
              Text(
                text = res.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
              )
            }
            is DatabaseInitResult.AwaitingActivation -> {
              Text(
                text = res.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
            }
            null -> {
              Text(
                text = "Initializing local Room SQLite database...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
            }
          }
          Spacer(Modifier.height(12.dp))
          val coveragePct = if (overall.totalQuestions > 0) {
            (overall.attemptedUnique * 100f) / overall.totalQuestions
          } else 0f
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Bank Coverage: ${overall.attemptedUnique} / ${overall.totalQuestions} attempted",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
              text = "${coveragePct.toInt()}%",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
          Spacer(Modifier.height(6.dp))
          LinearProgressIndicator(
            progress = { (coveragePct / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
              .fillMaxWidth()
              .height(8.dp)
              .clip(RoundedCornerShape(4.dp)),
          )
        }
      }
    }

    // 2. Protected Study Vault Card (PDFs, Notes, Past Papers & Reference Diagrams)
    item {
      val activated = drmGateState as? DrmGateState.Activated
      val protectedAssetCount = activated?.manifest?.assets?.count { it.assetType != "mcqs" } ?: 0
      Card(
        modifier = Modifier
          .fillMaxWidth()
          .clickable(onClick = onOpenVault),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            ) {
              Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                  .padding(10.dp)
                  .size(24.dp),
              )
            }
            Spacer(Modifier.width(12.dp))
            Column {
              Text(
                text = "Protected Study Vault",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "$protectedAssetCount AES-256-GCM encrypted PDFs, Notes, Past Papers & Diagrams",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
              )
            }
          }
          FilledTonalButton(onClick = onOpenVault) {
            Text("Open")
          }
        }
      }
    }

    // 3. Resume Incomplete Session Banner (if any)
    if (incompleteSessions.isNotEmpty()) {
      item {
        ResumeSessionCard(
          session = incompleteSessions.first(),
          onResume = { onResumeSession(incompleteSessions.first().sessionId) },
        )
      }
    }

    // 3. Streak & Today's Activity
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = semantic.warningContainer,
            ) {
              Icon(
                imageVector = Icons.Filled.LocalFireDepartment,
                contentDescription = null,
                tint = semantic.warning,
                modifier = Modifier
                  .padding(10.dp)
                  .size(26.dp),
              )
            }
            Spacer(Modifier.width(12.dp))
            Column {
              Text(
                text = "${streak.currentStreakDays}-Day Practice Streak",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "Today: ${streak.todayQuestionsCount} Qs answered • Best streak: ${streak.longestStreakDays} days",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          val overallAcc = if (overall.totalAttempts > 0) {
            (overall.totalCorrectAttempts * 100) / overall.totalAttempts
          } else 0
          Column(horizontalAlignment = Alignment.End) {
            Text(
              text = "$overallAcc%",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = semantic.correct,
            )
            Text(
              text = "Accuracy",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // 4. Quick Launch 2x2 Grid
    item {
      Text(
        text = "Study & Exam Modes",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
      Spacer(Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        QuickActionCard(
          title = "Practice Quiz",
          subtitle = "Unlimited untimed",
          icon = Icons.Filled.Quiz,
          accent = MaterialTheme.colorScheme.primary,
          onClick = { onStartQuizSetup("PRACTICE", "ALL", "ALL") },
          modifier = Modifier.weight(1f),
        )
        QuickActionCard(
          title = "Timed Exam",
          subtitle = "Mock test simulator",
          icon = Icons.Filled.Timer,
          accent = MaterialTheme.colorScheme.tertiary,
          onClick = { onStartQuizSetup("TIMED_EXAM", "ALL", "ALL") },
          modifier = Modifier.weight(1f),
        )
      }
      Spacer(Modifier.height(10.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        QuickActionCard(
          title = "Wrong Bank",
          subtitle = "${overall.unresolvedIncorrectCount} unresolved",
          icon = Icons.Filled.ErrorOutline,
          accent = semantic.wrong,
          onClick = onOpenIncorrectBank,
          modifier = Modifier.weight(1f),
        )
        QuickActionCard(
          title = "Bookmarks",
          subtitle = "${overall.bookmarkCount} saved",
          icon = Icons.Filled.Bookmark,
          accent = semantic.warning,
          onClick = onOpenBookmarks,
          modifier = Modifier.weight(1f),
        )
      }
    }

    // 5. Subjects Breakdown
    item {
      Text(
        text = "ENT Subjects",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
    }

    items(subjects, key = { it.name }) { sub ->
      SubjectDashboardCard(
        subject = sub,
        onBrowse = { onOpenBrowseSubject(sub.name) },
        onPractice = { onStartQuizSetup("PRACTICE", sub.name, "ALL") },
      )
    }
  }
}

@Composable
private fun ResumeSessionCard(
  session: QuizSessionEntity,
  onResume: () -> Unit,
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "Resume Incomplete ${if (session.mode == "TIMED_EXAM") "Timed Exam" else "Quiz"}",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Text(
          text = "${session.title} (${session.answeredCount}/${session.totalQuestions} answered)",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
      }
      Spacer(Modifier.width(10.dp))
      Button(onClick = onResume) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Resume")
      }
    }
  }
}

@Composable
private fun QuickActionCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  accent: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier
      .clip(RoundedCornerShape(16.dp))
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.14f),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = accent,
          modifier = Modifier
            .padding(9.dp)
            .size(22.dp),
        )
      }
      Spacer(Modifier.width(10.dp))
      Column {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun SubjectDashboardCard(
  subject: SubjectSummaryRow,
  onBrowse: () -> Unit,
  onPractice: () -> Unit,
) {
  val accent = subjectAccentColor(subject.name)
  val progress = if (subject.totalQuestions > 0) {
    subject.attemptedQuestions.toFloat() / subject.totalQuestions.toFloat()
  } else 0f

  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          SubjectBadge(subject = subject.name)
          if (!subject.isBundled) {
            Spacer(Modifier.width(6.dp))
            Text(
              text = "Imported",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
        }
        Text(
          text = "${subject.totalQuestions} MCQs",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = accent,
        )
      }
      Spacer(Modifier.height(6.dp))
      Text(
        text = subject.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(10.dp))
      LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        color = accent,
        modifier = Modifier
          .fillMaxWidth()
          .height(6.dp)
          .clip(RoundedCornerShape(3.dp)),
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = "Attempted ${subject.attemptedQuestions}/${subject.totalQuestions} • " +
          "Bookmarks: ${subject.bookmarkedQuestions} • Wrong: ${subject.incorrectQuestions}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(12.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onBrowse, modifier = Modifier.weight(1f)) {
          Text("Browse MCQs")
        }
        Button(onClick = onPractice, modifier = Modifier.weight(1f)) {
          Text("Practice")
        }
      }
    }
  }
}
