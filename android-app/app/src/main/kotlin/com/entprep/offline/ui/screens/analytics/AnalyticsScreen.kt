package com.entprep.offline.ui.screens.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.entity.DailyPracticeEntity
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.StreakSummary
import com.entprep.offline.ui.components.EmptyStateBox
import com.entprep.offline.ui.components.StatTile
import com.entprep.offline.ui.screens.quiz.SessionHistoryCard
import com.entprep.offline.ui.theme.LocalSemanticColors
import com.entprep.offline.ui.theme.subjectAccentColor
import java.time.LocalDate
import java.util.Locale

@Composable
fun AnalyticsScreen(
  repository: EntRepository,
  onOpenSessionReview: (String) -> Unit,
  onOpenActiveSession: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = LocalSemanticColors.current
  val stats by repository.observeOverallStats().collectAsState(initial = null)
  val subjectAnalytics by repository.observeSubjectAnalytics().collectAsState(initial = emptyList())
  val chapterAnalytics by repository.observeChapterAnalytics().collectAsState(initial = emptyList())
  val dailyActivity by repository.observeRecentDailyPractice(30).collectAsState(initial = emptyList())
  val streak by repository.observeStreakSummary().collectAsState(initial = StreakSummary())
  val recentSessions by repository.observeRecentSessions(30).collectAsState(initial = emptyList())

  val overallAccuracyPct = remember(stats) {
    val s = stats
    if (s == null || s.totalAttempts == 0) 0 else ((s.totalCorrectAttempts * 100f) / s.totalAttempts).toInt()
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Column {
        Text(
          text = "Offline Performance Analytics",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "Computed locally from your SQLite study & examination records",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    // Top Metrics Grid
    item {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          StatTile(
            label = "Bank Coverage",
            value = "${stats?.attemptedUnique ?: 0}/${stats?.totalQuestions ?: 1434}",
            subtitle = "Unique MCQs tested",
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
          )
          StatTile(
            label = "Overall Accuracy",
            value = if ((stats?.totalAttempts ?: 0) > 0) "$overallAccuracyPct%" else "--",
            subtitle = "${stats?.totalCorrectAttempts ?: 0}/${stats?.totalAttempts ?: 0} attempts",
            accent = semantic.correct,
            modifier = Modifier.weight(1f),
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          StatTile(
            label = "Timed Exams",
            value = "${stats?.completedExamCount ?: 0}",
            subtitle = if ((stats?.completedExamCount ?: 0) > 0) {
              "Best: ${stats?.bestExamScore?.toInt() ?: 0}% • Avg: ${stats?.avgExamScore?.toInt() ?: 0}%"
            } else {
              "Best: --"
            },
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f),
          )
          StatTile(
            label = "Study Streak",
            value = "${streak.currentStreakDays}d",
            subtitle = "Longest: ${streak.longestStreakDays}d • ${streak.totalActiveDays} active days",
            accent = semantic.warning,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    // 14-Day Activity Chart
    item {
      DailyActivityChartCard(
        dailyActivity = dailyActivity,
        barColor = MaterialTheme.colorScheme.primary,
        correctBarColor = semantic.correct,
      )
    }

    // Subject Mastery Breakdown
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Subject Mastery & Accuracy",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          subjectAnalytics.forEach { row ->
            val coverage = if (row.totalQuestions > 0) {
              row.attemptedUnique.toFloat() / row.totalQuestions.toFloat()
            } else {
              0f
            }
            val accPct = if (row.totalAttempts > 0) {
              ((row.correctAttempts * 100f) / row.totalAttempts).toInt()
            } else {
              null
            }
            val accent = subjectAccentColor(row.subjectName)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = row.subjectName,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = accent,
                )
                Text(
                  text = if (accPct != null) {
                    "$accPct% accuracy • ${row.attemptedUnique}/${row.totalQuestions} covered"
                  } else {
                    "0/${row.totalQuestions} covered"
                  },
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              LinearProgressIndicator(
                progress = { coverage },
                color = accent,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp),
              )
            }
          }
        }
      }
    }

    // Chapter Breakdown (Weakest Chapters First)
    val attemptedChapters = chapterAnalytics.filter { it.totalAttempts > 0 }
    if (attemptedChapters.isNotEmpty()) {
      item {
        val sortedByNeed = attemptedChapters.sortedBy { row ->
          row.correctAttempts.toFloat() / row.totalAttempts.toFloat()
        }
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "Chapter Accuracy (Focus Areas First)",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            sortedByNeed.forEach { ch ->
              val ratio = ch.correctAttempts.toFloat() / ch.totalAttempts.toFloat()
              val pct = (ratio * 100f).toInt()
              val barColor = if (pct >= 70) semantic.correct else if (pct >= 50) semantic.warning else semantic.wrong
              Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "${ch.subjectName} • ${ch.chapterName}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                  )
                  Text(
                    text = "$pct% (${ch.correctAttempts}/${ch.totalAttempts})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = barColor,
                  )
                }
                LinearProgressIndicator(
                  progress = { ratio },
                  color = barColor,
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                )
              }
            }
          }
        }
      }
    }

    // Quiz & Exam History
    item {
      Text(
        text = "Past Quizzes & Examinations",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
    }

    if (recentSessions.isEmpty()) {
      item {
        EmptyStateBox(
          icon = Icons.Filled.Analytics,
          title = "No completed assessments yet",
          subtitle = "Complete a Practice Quiz or Timed Exam to view longitudinal scores, chapter focus areas, and streaks.",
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
private fun DailyActivityChartCard(
  dailyActivity: List<DailyPracticeEntity>,
  barColor: androidx.compose.ui.graphics.Color,
  correctBarColor: androidx.compose.ui.graphics.Color,
) {
  val today = remember { LocalDate.now() }
  val dayMap = remember(dailyActivity) { dailyActivity.associateBy { it.dateIso } }
  val last14Days = remember(today, dayMap) {
    (13 downTo 0).map { offset ->
      val d = today.minusDays(offset.toLong())
      val entry = dayMap[d.toString()]
      Triple(d, entry?.questionsAnswered ?: 0, entry?.correctAnswers ?: 0)
    }
  }
  val maxQuestions = (last14Days.maxOfOrNull { it.second } ?: 0).coerceAtLeast(5)
  val total14 = last14Days.sumOf { it.second }

  Card(
    modifier = Modifier.fillMaxWidth(),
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
        Text(
          text = "14-Day Practice Volume",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "$total14 questions",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.SemiBold,
        )
      }
      Spacer(Modifier.height(12.dp))

      val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
      Canvas(
        modifier = Modifier
          .fillMaxWidth()
          .height(92.dp),
      ) {
        val count = last14Days.size
        val slotW = size.width / count
        val barW = (slotW * 0.56f).coerceAtLeast(6f)
        val radius = CornerRadius(6f, 6f)

        last14Days.forEachIndexed { idx, (_, answered, correct) ->
          val x = idx * slotW + (slotW - barW) / 2f
          // Background slot track
          drawRoundRect(
            color = trackColor,
            topLeft = Offset(x, 0f),
            size = Size(barW, size.height),
            cornerRadius = radius,
          )
          if (answered > 0) {
            val totalH = (answered.toFloat() / maxQuestions.toFloat()).coerceIn(0.08f, 1f) * size.height
            drawRoundRect(
              color = barColor.copy(alpha = 0.45f),
              topLeft = Offset(x, size.height - totalH),
              size = Size(barW, totalH),
              cornerRadius = radius,
            )
            if (correct > 0) {
              val corrH = (correct.toFloat() / maxQuestions.toFloat()).coerceIn(0.05f, 1f) * size.height
              drawRoundRect(
                color = correctBarColor,
                topLeft = Offset(x, size.height - corrH),
                size = Size(barW, corrH),
                cornerRadius = radius,
              )
            }
          }
        }
      }

      Spacer(Modifier.height(6.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = String.format(Locale.US, "%s %d", last14Days.first().first.month.name.take(3), last14Days.first().first.dayOfMonth),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "Green = Correct • Blue = Answered",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "Today",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
