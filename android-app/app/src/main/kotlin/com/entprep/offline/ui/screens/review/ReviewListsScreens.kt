package com.entprep.offline.ui.screens.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.QuizConfig
import com.entprep.offline.data.repository.QuizMode
import com.entprep.offline.ui.components.BookmarkToggleButton
import com.entprep.offline.ui.components.EmptyStateBox
import com.entprep.offline.ui.components.PillTag
import com.entprep.offline.ui.components.SecureScreenEffect
import com.entprep.offline.ui.components.SubjectBadge
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookmarksScreen(
  repository: EntRepository,
  onBack: () -> Unit,
  onOpenQuestion: (questionId: String, subject: String) -> Unit,
  onStartBookmarkQuiz: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current
  val bookmarks by repository.observeBookmarkedQuestions().collectAsState(initial = emptyList())
  var selectedSubject by remember { mutableStateOf("ALL") }

  val subjectNames = remember(bookmarks) {
    bookmarks.map { it.question.subjectName }.distinct().sorted()
  }
  val filtered = remember(bookmarks, selectedSubject) {
    if (selectedSubject == "ALL") bookmarks else bookmarks.filter { it.question.subjectName == selectedSubject }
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
            Text("Bookmarked Questions", fontWeight = FontWeight.Bold)
            Text(
              text = "${bookmarks.size} saved locally",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      if (bookmarks.isNotEmpty()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = selectedSubject == "ALL",
            onClick = { selectedSubject = "ALL" },
            label = { Text("All (${bookmarks.size})") },
          )
          subjectNames.forEach { subj ->
            val cnt = bookmarks.count { it.question.subjectName == subj }
            FilterChip(
              selected = selectedSubject == subj,
              onClick = { selectedSubject = subj },
              label = { Text("$subj ($cnt)") },
            )
          }
        }

        Button(
          onClick = {
            scope.launch {
              val id = repository.startQuizSession(
                QuizConfig(
                  mode = QuizMode.BOOKMARK_REVIEW,
                  title = if (selectedSubject == "ALL") "Bookmarks Review Quiz" else "$selectedSubject Bookmarks Quiz",
                  subjects = if (selectedSubject == "ALL") emptyList() else listOf(selectedSubject),
                  filterMode = "BOOKMARKED",
                  questionCount = filtered.size.coerceAtLeast(1),
                )
              )
              onStartBookmarkQuiz(id)
            }
          },
          enabled = filtered.isNotEmpty(),
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
          shape = RoundedCornerShape(12.dp),
        ) {
          Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Quiz Bookmarked (${filtered.size})")
        }
      }

      if (filtered.isEmpty()) {
        EmptyStateBox(
          icon = Icons.Filled.Bookmark,
          title = "No bookmarked questions",
          subtitle = "Tap the bookmark icon on any question while browsing or taking a quiz to save it with personal study notes.",
        )
      } else {
        LazyColumn(
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(filtered, key = { it.question.id }) { state ->
            val q = state.question
            val note = state.bookmark?.note.orEmpty()
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenQuestion(q.id, q.subjectName) },
              shape = RoundedCornerShape(16.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              Column(modifier = Modifier.padding(14.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    SubjectBadge(q.subjectName)
                    Text(
                      text = q.id,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                  BookmarkToggleButton(
                    isBookmarked = true,
                    onToggle = { scope.launch { repository.toggleBookmark(q.id) } },
                    modifier = Modifier.size(32.dp),
                  )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                  text = q.stem,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 3,
                  overflow = TextOverflow.Ellipsis,
                )
                if (note.isNotBlank()) {
                  Spacer(Modifier.height(8.dp))
                  Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Text(
                      text = "Note: $note",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSecondaryContainer,
                      modifier = Modifier.padding(8.dp),
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  PillTag(text = q.chapterName)
                  if (q.keyCorrected) {
                    PillTag(
                      text = "Key Corrected",
                      containerColor = semantic.warningContainer,
                      contentColor = semantic.warning,
                      icon = Icons.Filled.Verified,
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
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IncorrectBankScreen(
  repository: EntRepository,
  onBack: () -> Unit,
  onOpenQuestion: (questionId: String, subject: String) -> Unit,
  onStartIncorrectQuiz: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current
  var includeResolved by remember { mutableStateOf(false) }

  val items by remember(includeResolved) {
    repository.observeIncorrectQuestions(includeResolved)
  }.collectAsState(initial = emptyList())

  val unresolvedCount = remember(items) {
    items.count { it.incorrectRecord?.isResolved == false }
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
            Text("Incorrect Questions Bank", fontWeight = FontWeight.Bold)
            Text(
              text = "$unresolvedCount unresolved • tracked locally",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FilterChip(
          selected = !includeResolved,
          onClick = { includeResolved = false },
          label = { Text("Unresolved Only") },
        )
        FilterChip(
          selected = includeResolved,
          onClick = { includeResolved = true },
          label = { Text("Show All (incl. Mastered)") },
        )
      }

      if (unresolvedCount > 0) {
        Button(
          onClick = {
            scope.launch {
              val id = repository.startQuizSession(
                QuizConfig(
                  mode = QuizMode.INCORRECT_REVIEW,
                  title = "Incorrect Questions Drill",
                  filterMode = "INCORRECT",
                  questionCount = unresolvedCount,
                )
              )
              onStartIncorrectQuiz(id)
            }
          },
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
          shape = RoundedCornerShape(12.dp),
        ) {
          Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Practice Unresolved Mistakes ($unresolvedCount)")
        }
      }

      if (items.isEmpty()) {
        EmptyStateBox(
          icon = Icons.Filled.CheckCircle,
          title = if (includeResolved) "No missed questions recorded" else "Zero unresolved mistakes!",
          subtitle = "Questions you answer incorrectly in Practice Quizzes, Timed Exams, or Quick Check are automatically queued here for targeted review.",
        )
      } else {
        LazyColumn(
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(items, key = { it.question.id }) { state ->
            val q = state.question
            val rec = state.incorrectRecord
            val isResolved = rec?.isResolved == true
            val wrongCount = rec?.wrongCount ?: 1

            Card(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenQuestion(q.id, q.subjectName) },
              shape = RoundedCornerShape(16.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              Column(modifier = Modifier.padding(14.dp)) {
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
                    SubjectBadge(q.subjectName)
                    PillTag(text = q.id)
                    if (isResolved) {
                      PillTag(
                        text = "Mastered",
                        containerColor = semantic.correctContainer,
                        contentColor = semantic.correct,
                        icon = Icons.Filled.CheckCircle,
                      )
                    } else {
                      PillTag(
                        text = "Wrong x$wrongCount",
                        containerColor = semantic.wrongContainer,
                        contentColor = semantic.wrong,
                        icon = Icons.Filled.Error,
                      )
                    }
                  }
                  OutlinedButton(
                    onClick = {
                      scope.launch { repository.setIncorrectResolved(q.id, !isResolved) }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  ) {
                    Text(
                      text = if (isResolved) "Re-open" else "Mastered",
                      style = MaterialTheme.typography.labelSmall,
                    )
                  }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                  text = q.stem,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 3,
                  overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                  text = q.chapterName,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }
}
