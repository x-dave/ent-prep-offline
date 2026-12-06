package com.entprep.offline.ui.screens.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.model.QuestionBrowseRow
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.ui.components.BookmarkToggleButton
import com.entprep.offline.ui.components.EmptyStateBox
import com.entprep.offline.ui.components.PillTag
import com.entprep.offline.ui.components.SubjectBadge
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowseScreen(
  repository: EntRepository,
  initialSubject: String = "ALL",
  onOpenQuestion: (questionId: String, filterSubject: String, filterChapter: String) -> Unit,
  onPracticeFiltered: (subject: String, chapter: String, filterMode: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current

  var searchQuery by rememberSaveable { mutableStateOf("") }
  var selectedSubject by rememberSaveable(initialSubject) { mutableStateOf(initialSubject) }
  var selectedChapter by rememberSaveable { mutableStateOf("ALL") }
  var selectedSourceTag by rememberSaveable { mutableStateOf("ALL") }
  var bookmarkedOnly by rememberSaveable { mutableStateOf(false) }
  var incorrectOnly by rememberSaveable { mutableStateOf(false) }
  var keyCorrectedOnly by rememberSaveable { mutableStateOf(false) }
  var unattemptedOnly by rememberSaveable { mutableStateOf(false) }

  var chapterMenuExpanded by remember { mutableStateOf(false) }
  var tagMenuExpanded by remember { mutableStateOf(false) }
  var allSourceTags by remember { mutableStateOf<List<String>>(emptyList()) }

  LaunchedEffect(Unit) {
    allSourceTags = repository.getAllSourceTags()
  }

  // Sync subject filter when user navigates from Home subject card
  LaunchedEffect(initialSubject) {
    if (initialSubject != selectedSubject) {
      selectedSubject = initialSubject
      selectedChapter = "ALL"
    }
  }

  val subjects by repository.observeSubjectsWithStats().collectAsState(initial = emptyList())
  val chapters by remember(selectedSubject) {
    repository.observeChaptersWithCounts(selectedSubject)
  }.collectAsState(initial = emptyList())

  val questions by remember(
    selectedSubject,
    selectedChapter,
    selectedSourceTag,
    bookmarkedOnly,
    incorrectOnly,
    keyCorrectedOnly,
    unattemptedOnly,
    searchQuery,
  ) {
    repository.observeFilteredQuestions(
      subject = selectedSubject,
      chapter = selectedChapter,
      sourceTag = selectedSourceTag,
      bookmarkedOnly = bookmarkedOnly,
      incorrectOnly = incorrectOnly,
      keyCorrectedOnly = keyCorrectedOnly,
      unattemptedOnly = unattemptedOnly,
      searchQuery = searchQuery,
    )
  }.collectAsState(initial = emptyList())

  val hasActiveFilter = selectedSubject != "ALL" ||
    selectedChapter != "ALL" ||
    selectedSourceTag != "ALL" ||
    bookmarkedOnly ||
    incorrectOnly ||
    keyCorrectedOnly ||
    unattemptedOnly ||
    searchQuery.isNotBlank()

  Column(modifier = modifier.fillMaxSize()) {
    // Search Field
    OutlinedTextField(
      value = searchQuery,
      onValueChange = { searchQuery = it },
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 10.dp),
      placeholder = {
        Text("Search stems, options, explanations, chapters, or ID...")
      },
      leadingIcon = {
        Icon(Icons.Filled.Search, contentDescription = "Search MCQs")
      },
      trailingIcon = {
        if (searchQuery.isNotEmpty()) {
          IconButton(onClick = { searchQuery = "" }) {
            Icon(Icons.Filled.Clear, contentDescription = "Clear search")
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
    )

    // Subject Filter Chips
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val totalCount = subjects.sumOf { it.totalQuestions }
      FilterChip(
        selected = selectedSubject == "ALL",
        onClick = {
          selectedSubject = "ALL"
          selectedChapter = "ALL"
        },
        label = { Text("All ($totalCount)") },
      )
      subjects.forEach { subj ->
        FilterChip(
          selected = selectedSubject == subj.name,
          onClick = {
            selectedSubject = subj.name
            selectedChapter = "ALL"
          },
          label = { Text("${subj.name} (${subj.totalQuestions})") },
        )
      }
    }

    // Chapter & Source Tag Dropdowns + Status Chips
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Chapter selector
      Box {
        OutlinedButton(
          onClick = { chapterMenuExpanded = true },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(10.dp),
        ) {
          Text(
            text = if (selectedChapter == "ALL") "Chapter: All" else selectedChapter,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
          expanded = chapterMenuExpanded,
          onDismissRequest = { chapterMenuExpanded = false },
        ) {
          DropdownMenuItem(
            text = { Text("All Chapters") },
            onClick = {
              selectedChapter = "ALL"
              chapterMenuExpanded = false
            },
          )
          chapters.forEach { ch ->
            val label = if (selectedSubject == "ALL") {
              "${ch.subjectName}: ${ch.chapterName} (${ch.count})"
            } else {
              "${ch.chapterName} (${ch.count})"
            }
            DropdownMenuItem(
              text = { Text(label) },
              onClick = {
                if (selectedSubject == "ALL") {
                  selectedSubject = ch.subjectName
                }
                selectedChapter = ch.chapterName
                chapterMenuExpanded = false
              },
            )
          }
        }
      }

      // Source Tag selector
      if (allSourceTags.isNotEmpty()) {
        Box {
          OutlinedButton(
            onClick = { tagMenuExpanded = true },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(
              text = if (selectedSourceTag == "ALL") "Exam Tag: All" else selectedSourceTag,
              style = MaterialTheme.typography.labelMedium,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
          }
          DropdownMenu(
            expanded = tagMenuExpanded,
            onDismissRequest = { tagMenuExpanded = false },
          ) {
            DropdownMenuItem(
              text = { Text("All Exam Tags") },
              onClick = {
                selectedSourceTag = "ALL"
                tagMenuExpanded = false
              },
            )
            allSourceTags.forEach { tag ->
              DropdownMenuItem(
                text = { Text(tag) },
                onClick = {
                  selectedSourceTag = tag
                  tagMenuExpanded = false
                },
              )
            }
          }
        }
      }

      FilterChip(
        selected = bookmarkedOnly,
        onClick = { bookmarkedOnly = !bookmarkedOnly },
        label = { Text("Bookmarked") },
        leadingIcon = {
          Icon(Icons.Filled.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp))
        },
      )
      FilterChip(
        selected = incorrectOnly,
        onClick = { incorrectOnly = !incorrectOnly },
        label = { Text("Incorrect") },
        leadingIcon = {
          Icon(Icons.Filled.Error, contentDescription = null, modifier = Modifier.size(16.dp))
        },
      )
      FilterChip(
        selected = keyCorrectedOnly,
        onClick = { keyCorrectedOnly = !keyCorrectedOnly },
        label = { Text("Key Corrected") },
        leadingIcon = {
          Icon(Icons.Filled.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
        },
      )
      FilterChip(
        selected = unattemptedOnly,
        onClick = { unattemptedOnly = !unattemptedOnly },
        label = { Text("Unattempted") },
      )
    }

    // Count Summary & Actions Row
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text(
          text = "${questions.size} MCQs shown",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
        )
        Text(
          text = "Offline SQLite query",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (hasActiveFilter) {
          TextButton(
            onClick = {
              searchQuery = ""
              selectedSubject = "ALL"
              selectedChapter = "ALL"
              selectedSourceTag = "ALL"
              bookmarkedOnly = false
              incorrectOnly = false
              keyCorrectedOnly = false
              unattemptedOnly = false
            },
          ) {
            Text("Reset")
          }
        }
        if (questions.isNotEmpty()) {
          val derivedFilterMode = when {
            bookmarkedOnly -> "BOOKMARKED"
            incorrectOnly -> "INCORRECT"
            keyCorrectedOnly -> "KEY_CORRECTED"
            unattemptedOnly -> "UNATTEMPTED"
            else -> "ALL"
          }
          FilledTonalButton(
            onClick = {
              onPracticeFiltered(selectedSubject, selectedChapter, derivedFilterMode)
            },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Quiz Filtered")
          }
        }
      }
    }

    if (questions.isEmpty()) {
      EmptyStateBox(
        icon = Icons.Filled.FilterList,
        title = "No matching questions",
        subtitle = "Try clearing your search query or adjusting the subject, chapter, and status filters.",
      )
    } else {
      LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(
          items = questions,
          key = { it.question.id },
        ) { row ->
          BrowseQuestionCard(
            row = row,
            semanticCorrectColor = semantic.correct,
            semanticWrongColor = semantic.wrong,
            semanticWarningColor = semantic.warning,
            onClick = {
              onOpenQuestion(row.question.id, selectedSubject, selectedChapter)
            },
            onToggleBookmark = {
              scope.launch { repository.toggleBookmark(row.question.id) }
            },
          )
        }
        item {
          Spacer(Modifier.height(16.dp))
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowseQuestionCard(
  row: QuestionBrowseRow,
  semanticCorrectColor: androidx.compose.ui.graphics.Color,
  semanticWrongColor: androidx.compose.ui.graphics.Color,
  semanticWarningColor: androidx.compose.ui.graphics.Color,
  onClick: () -> Unit,
  onToggleBookmark: () -> Unit,
) {
  val q = row.question
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          SubjectBadge(q.subjectName)
          Text(
            text = q.id,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (q.origNum.isNotBlank()) {
            Text(
              text = "#${q.origNum}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        BookmarkToggleButton(
          isBookmarked = row.isBookmarked,
          onToggle = onToggleBookmark,
          modifier = Modifier.size(34.dp),
        )
      }

      Spacer(Modifier.height(6.dp))
      Text(
        text = q.stem,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
      )

      Spacer(Modifier.height(10.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        PillTag(text = q.chapterName)
        if (!q.isSingleSelect) {
          PillTag(
            text = "Multi-Select",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
          )
        }
        if (q.keyCorrected) {
          PillTag(
            text = "Key Corrected",
            containerColor = semanticWarningColor.copy(alpha = 0.16f),
            contentColor = semanticWarningColor,
            icon = Icons.Filled.Verified,
          )
        }
        if (row.isIncorrectUnresolved) {
          PillTag(
            text = "Wrong x${row.wrongCount ?: 1}",
            containerColor = semanticWrongColor.copy(alpha = 0.14f),
            contentColor = semanticWrongColor,
            icon = Icons.Filled.Error,
          )
        } else if (row.everCorrect) {
          PillTag(
            text = "Correct",
            containerColor = semanticCorrectColor.copy(alpha = 0.14f),
            contentColor = semanticCorrectColor,
            icon = Icons.Filled.CheckCircle,
          )
        }
      }
    }
  }
}
