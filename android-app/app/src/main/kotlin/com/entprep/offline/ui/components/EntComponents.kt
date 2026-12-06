package com.entprep.offline.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.entprep.offline.ui.theme.LocalSemanticColors
import com.entprep.offline.ui.theme.subjectAccentColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SubjectBadge(subject: String, modifier: Modifier = Modifier) {
  val accent = subjectAccentColor(subject)
  Surface(
    modifier = modifier,
    color = accent.copy(alpha = 0.14f),
    shape = RoundedCornerShape(8.dp),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
  ) {
    Text(
      text = subject,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      color = accent,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    )
  }
}

@Composable
fun PillTag(
  text: String,
  containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
  contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
  icon: ImageVector? = null,
) {
  Surface(
    color = containerColor,
    shape = RoundedCornerShape(8.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = contentColor,
          modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(4.dp))
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = contentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun BookmarkToggleButton(
  isBookmarked: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = LocalSemanticColors.current
  IconButton(onClick = onToggle, modifier = modifier) {
    Icon(
      imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
      contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark question",
      tint = if (isBookmarked) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

enum class OptionVisualState {
  UNSELECTED,
  SELECTED_UNGRADED,
  CORRECT_SELECTED,
  CORRECT_MISSED,
  WRONG_SELECTED,
}

@Composable
fun McqOptionCard(
  letter: String,
  text: String,
  isSingleSelect: Boolean,
  isSelected: Boolean,
  visualState: OptionVisualState,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = LocalSemanticColors.current
  val (bgColor, borderColor, textColor) = when (visualState) {
    OptionVisualState.UNSELECTED -> Triple(
      MaterialTheme.colorScheme.surfaceContainerLowest,
      MaterialTheme.colorScheme.outlineVariant,
      MaterialTheme.colorScheme.onSurface,
    )
    OptionVisualState.SELECTED_UNGRADED -> Triple(
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
      MaterialTheme.colorScheme.primary,
      MaterialTheme.colorScheme.onSurface,
    )
    OptionVisualState.CORRECT_SELECTED -> Triple(
      semantic.correctContainer.copy(alpha = 0.75f),
      semantic.correct,
      MaterialTheme.colorScheme.onSurface,
    )
    OptionVisualState.CORRECT_MISSED -> Triple(
      semantic.correctContainer.copy(alpha = 0.4f),
      semantic.correct,
      MaterialTheme.colorScheme.onSurface,
    )
    OptionVisualState.WRONG_SELECTED -> Triple(
      semantic.wrongContainer.copy(alpha = 0.75f),
      semantic.wrong,
      MaterialTheme.colorScheme.onSurface,
    )
  }

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .clickable(enabled = enabled, onClick = onClick),
    color = bgColor,
    shape = RoundedCornerShape(14.dp),
    border = BorderStroke(
      width = if (visualState == OptionVisualState.UNSELECTED) 1.dp else 1.8.dp,
      color = borderColor,
    ),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (isSingleSelect) {
        RadioButton(
          selected = isSelected,
          onClick = null,
          enabled = enabled,
        )
      } else {
        Checkbox(
          checked = isSelected,
          onCheckedChange = null,
          enabled = enabled,
        )
      }
      Spacer(Modifier.width(6.dp))
      Box(
        modifier = Modifier
          .size(26.dp)
          .clip(CircleShape)
          .background(
            when (visualState) {
              OptionVisualState.CORRECT_SELECTED, OptionVisualState.CORRECT_MISSED -> semantic.correct
              OptionVisualState.WRONG_SELECTED -> semantic.wrong
              OptionVisualState.SELECTED_UNGRADED -> MaterialTheme.colorScheme.primary
              OptionVisualState.UNSELECTED -> MaterialTheme.colorScheme.surfaceVariant
            }
          ),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = letter,
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = if (visualState == OptionVisualState.UNSELECTED) {
            MaterialTheme.colorScheme.onSurfaceVariant
          } else {
            Color.White
          },
        )
      }
      Spacer(Modifier.width(12.dp))
      Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = textColor,
        modifier = Modifier.weight(1f),
      )
      when (visualState) {
        OptionVisualState.CORRECT_SELECTED, OptionVisualState.CORRECT_MISSED -> {
          Spacer(Modifier.width(8.dp))
          Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = "Correct option",
            tint = semantic.correct,
            modifier = Modifier.size(20.dp),
          )
        }
        OptionVisualState.WRONG_SELECTED -> {
          Spacer(Modifier.width(8.dp))
          Icon(
            imageVector = Icons.Filled.Error,
            contentDescription = "Wrong selection",
            tint = semantic.wrong,
            modifier = Modifier.size(20.dp),
          )
        }
        else -> Unit
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClinicalExplanationCard(
  explanation: String,
  keyCorrected: Boolean,
  correctOptionsSummary: String,
  pdfStarredSummary: String,
  sourceTags: List<String>,
  origNum: String,
  questionId: String,
  chapter: String,
  modifier: Modifier = Modifier,
) {
  val semantic = LocalSemanticColors.current
  Card(
    modifier = modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ),
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Filled.Info,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = "Clinical Explanation",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Spacer(Modifier.height(8.dp))
      Text(
        text = explanation,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      if (keyCorrected) {
        Spacer(Modifier.height(12.dp))
        Surface(
          color = semantic.warningContainer.copy(alpha = 0.6f),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.5f)),
        ) {
          Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Filled.Verified,
                contentDescription = null,
                tint = semantic.warning,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "Answer Key Corrected During Medical Verification",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = semantic.warning,
              )
            }
            Spacer(Modifier.height(4.dp))
            Text(
              text = "Verified Answer: $correctOptionsSummary",
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "Original PDF Key: $pdfStarredSummary",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      Spacer(Modifier.height(10.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        PillTag(text = questionId)
        if (origNum.isNotBlank()) {
          PillTag(text = "PDF #$origNum")
        }
        PillTag(text = chapter)
        sourceTags.forEach { tag ->
          PillTag(
            text = tag,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
          )
        }
      }
    }
  }
}

@Composable
fun StatTile(
  label: String,
  value: String,
  subtitle: String? = null,
  accent: Color = MaterialTheme.colorScheme.primary,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Text(
        text = value,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = accent,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
fun EmptyStateBox(
  icon: ImageVector,
  title: String,
  subtitle: String,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
      modifier = Modifier.size(52.dp),
    )
    Spacer(Modifier.height(12.dp))
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = subtitle,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

fun formatDurationSeconds(totalSeconds: Int): String {
  val s = totalSeconds.coerceAtLeast(0)
  val hrs = s / 3600
  val mins = (s % 3600) / 60
  val secs = s % 60
  return if (hrs > 0) {
    String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
  } else {
    String.format(Locale.US, "%02d:%02d", mins, secs)
  }
}

fun formatTimestampShort(epochMs: Long): String {
  val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)
  return fmt.format(Date(epochMs))
}

fun formatBytes(bytes: Long): String {
  if (bytes < 1024) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
  val mb = kb / 1024.0
  return String.format(Locale.US, "%.2f MB", mb)
}
