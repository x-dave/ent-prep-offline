package com.entprep.offline.ui.screens.quiz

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.QuizConfig
import com.entprep.offline.data.repository.QuizMode
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuizSetupScreen(
  repository: EntRepository,
  initialMode: String = "PRACTICE",
  preselectedSubject: String = "ALL",
  preselectedFilter: String = "ALL",
  onBack: () -> Unit,
  onSessionStarted: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current
  val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
  val subjects by repository.observeSubjectsWithStats().collectAsState(initial = emptyList())

  var mode by remember(initialMode) {
    mutableStateOf(
      when (initialMode) {
        QuizMode.TIMED_EXAM.dbValue -> QuizMode.TIMED_EXAM
        QuizMode.INCORRECT_REVIEW.dbValue -> QuizMode.INCORRECT_REVIEW
        QuizMode.BOOKMARK_REVIEW.dbValue -> QuizMode.BOOKMARK_REVIEW
        else -> QuizMode.PRACTICE
      }
    )
  }

  var selectedSubjects by remember(preselectedSubject) {
    mutableStateOf(
      if (preselectedSubject == "ALL" || preselectedSubject.isBlank()) emptyList() else listOf(preselectedSubject)
    )
  }
  var selectedChapter by remember { mutableStateOf("ALL") }
  var selectedSourceTag by remember { mutableStateOf("ALL") }
  var filterMode by remember(preselectedFilter) {
    mutableStateOf(
      when {
        mode == QuizMode.INCORRECT_REVIEW -> "INCORRECT"
        mode == QuizMode.BOOKMARK_REVIEW -> "BOOKMARKED"
        else -> preselectedFilter.ifBlank { "ALL" }
      }
    )
  }

  var questionCountChoice by remember { mutableIntStateOf(25) } // 0 means All available
  var examMinutesChoice by remember { mutableIntStateOf(45) }
  var randomizeOrder by remember { mutableStateOf(true) }
  var shuffleOptions by remember { mutableStateOf(true) }
  var initializedFromSettings by remember { mutableStateOf(false) }

  var availableCount by remember { mutableIntStateOf(0) }
  var allSourceTags by remember { mutableStateOf<List<String>>(emptyList()) }
  var chapterDropdownOpen by remember { mutableStateOf(false) }
  var tagDropdownOpen by remember { mutableStateOf(false) }
  var startError by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(settings) {
    if (!initializedFromSettings) {
      shuffleOptions = settings.shuffleOptionsInQuiz
      if (mode == QuizMode.TIMED_EXAM) {
        questionCountChoice = settings.defaultExamQuestionCount
        examMinutesChoice = settings.defaultExamDurationMinutes
      }
      initializedFromSettings = true
    }
  }

  LaunchedEffect(Unit) {
    allSourceTags = repository.getAllSourceTags()
  }

  val chapterSubjectParam = if (selectedSubjects.size == 1) selectedSubjects.first() else "ALL"
  val chapters by remember(chapterSubjectParam) {
    repository.observeChaptersWithCounts(chapterSubjectParam)
  }.collectAsState(initial = emptyList())

  LaunchedEffect(selectedSubjects, selectedChapter, selectedSourceTag, filterMode) {
    availableCount = withContext(Dispatchers.IO) {
      val useSubjectList = selectedSubjects.isNotEmpty()
      repository.database.questionDao().getCandidateQuestionIds(
        useSubjectList = useSubjectList,
        subjects = if (useSubjectList) selectedSubjects else listOf(""),
        chapter = selectedChapter,
        sourceTag = selectedSourceTag,
        filterMode = filterMode,
      ).size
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
          Text(
            text = "Configure Offline Session",
            fontWeight = FontWeight.Bold,
          )
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Mode selector
      SectionBlock(title = "1. Session Mode") {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(
            QuizMode.PRACTICE to "Practice Quiz",
            QuizMode.TIMED_EXAM to "Timed Exam",
            QuizMode.INCORRECT_REVIEW to "Mistakes Drill",
            QuizMode.BOOKMARK_REVIEW to "Bookmarks Quiz",
          ).forEach { (itemMode, label) ->
            FilterChip(
              selected = mode == itemMode,
              onClick = {
                mode = itemMode
                when (itemMode) {
                  QuizMode.INCORRECT_REVIEW -> filterMode = "INCORRECT"
                  QuizMode.BOOKMARK_REVIEW -> filterMode = "BOOKMARKED"
                  QuizMode.TIMED_EXAM -> {
                    if (filterMode == "INCORRECT" || filterMode == "BOOKMARKED") filterMode = "ALL"
                    questionCountChoice = settings.defaultExamQuestionCount
                    examMinutesChoice = settings.defaultExamDurationMinutes
                  }
                  QuizMode.PRACTICE -> {
                    if (filterMode == "INCORRECT" || filterMode == "BOOKMARKED") filterMode = "ALL"
                  }
                }
              },
              label = { Text(label) },
            )
          }
        }
      }

      // Subject filter
      SectionBlock(title = "2. Subjects") {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FilterChip(
            selected = selectedSubjects.isEmpty(),
            onClick = {
              selectedSubjects = emptyList()
              selectedChapter = "ALL"
            },
            label = { Text("All Subjects") },
          )
          subjects.forEach { subj ->
            val checked = subj.name in selectedSubjects
            FilterChip(
              selected = checked,
              onClick = {
                selectedSubjects = if (checked) {
                  selectedSubjects - subj.name
                } else {
                  selectedSubjects + subj.name
                }
                selectedChapter = "ALL"
              },
              label = { Text("${subj.name} (${subj.totalQuestions})") },
            )
          }
        }
      }

      // Chapter & Source tag
      SectionBlock(title = "3. Chapter & Exam Tag") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Box(modifier = Modifier.weight(1f)) {
            OutlinedButton(
              onClick = { chapterDropdownOpen = true },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = if (selectedChapter == "ALL") "All Chapters" else selectedChapter,
                maxLines = 1,
                modifier = Modifier.weight(1f),
              )
              Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
              expanded = chapterDropdownOpen,
              onDismissRequest = { chapterDropdownOpen = false },
            ) {
              DropdownMenuItem(
                text = { Text("All Chapters") },
                onClick = {
                  selectedChapter = "ALL"
                  chapterDropdownOpen = false
                },
              )
              chapters.forEach { ch ->
                DropdownMenuItem(
                  text = { Text("${ch.subjectName}: ${ch.chapterName} (${ch.count})") },
                  onClick = {
                    if (selectedSubjects.isEmpty()) {
                      selectedSubjects = listOf(ch.subjectName)
                    }
                    selectedChapter = ch.chapterName
                    chapterDropdownOpen = false
                  },
                )
              }
            }
          }

          if (allSourceTags.isNotEmpty()) {
            Box(modifier = Modifier.weight(1f)) {
              OutlinedButton(
                onClick = { tagDropdownOpen = true },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = if (selectedSourceTag == "ALL") "All Exam Tags" else selectedSourceTag,
                  maxLines = 1,
                  modifier = Modifier.weight(1f),
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
              }
              DropdownMenu(
                expanded = tagDropdownOpen,
                onDismissRequest = { tagDropdownOpen = false },
              ) {
                DropdownMenuItem(
                  text = { Text("All Exam Tags") },
                  onClick = {
                    selectedSourceTag = "ALL"
                    tagDropdownOpen = false
                  },
                )
                allSourceTags.forEach { tag ->
                  DropdownMenuItem(
                    text = { Text(tag) },
                    onClick = {
                      selectedSourceTag = tag
                      tagDropdownOpen = false
                    },
                  )
                }
              }
            }
          }
        }
      }

      // Pool filter
      SectionBlock(title = "4. Question Pool Filter") {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(
            "ALL" to "All Questions",
            "UNATTEMPTED" to "Unattempted",
            "INCORRECT" to "Unresolved Wrong",
            "BOOKMARKED" to "Bookmarked",
            "KEY_CORRECTED" to "Key Corrected (114)",
          ).forEach { (key, label) ->
            FilterChip(
              selected = filterMode == key,
              onClick = { filterMode = key },
              label = { Text(label) },
            )
          }
        }
      }

      // Question count
      SectionBlock(title = "5. Question Count") {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(10, 25, 50, 100, 0).forEach { countVal ->
            val label = if (countVal == 0) "All ($availableCount)" else "$countVal"
            FilterChip(
              selected = questionCountChoice == countVal,
              onClick = { questionCountChoice = countVal },
              label = { Text(label) },
            )
          }
        }
      }

      // Time Limit if Timed Exam
      if (mode == QuizMode.TIMED_EXAM) {
        SectionBlock(title = "6. Exam Time Limit") {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf(10, 20, 30, 45, 60, 90).forEach { mins ->
              FilterChip(
                selected = examMinutesChoice == mins,
                onClick = { examMinutesChoice = mins },
                label = { Text("$mins min") },
              )
            }
          }
        }
      }

      // Order & Shuffle Switches
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Randomize Question Order", style = MaterialTheme.typography.titleSmall)
              Text(
                "Shuffle sampled questions before starting",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = randomizeOrder, onCheckedChange = { randomizeOrder = it })
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Shuffle Answer Options", style = MaterialTheme.typography.titleSmall)
              Text(
                "Automatically disabled on \"All/Both\" order-dependent items",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = shuffleOptions, onCheckedChange = { shuffleOptions = it })
          }
        }
      }

      // Live SQLite Preview Banner
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (availableCount > 0) {
          MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
          semantic.wrongContainer
        },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Text(
            text = "Matching Questions in Local Database: $availableCount",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (availableCount > 0) MaterialTheme.colorScheme.onPrimaryContainer else semantic.wrong,
          )
          val effectiveCount = if (questionCountChoice == 0) availableCount else minOf(questionCountChoice, availableCount)
          Text(
            text = if (mode == QuizMode.TIMED_EXAM) {
              "Will generate $effectiveCount MCQs • $examMinutesChoice minutes • Offline Auto-Submit"
            } else {
              "Will generate $effectiveCount MCQs • Offline Practice & Rationales"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (availableCount > 0) MaterialTheme.colorScheme.onPrimaryContainer else semantic.wrong,
          )
        }
      }

      startError?.let { err ->
        Text(
          text = err,
          style = MaterialTheme.typography.bodyMedium,
          color = semantic.wrong,
        )
      }

      Button(
        onClick = {
          startError = null
          val subjTitle = if (selectedSubjects.isEmpty()) "All ENT" else selectedSubjects.joinToString("+")
          val titlePrefix = when (mode) {
            QuizMode.TIMED_EXAM -> "Timed Exam"
            QuizMode.INCORRECT_REVIEW -> "Mistakes Drill"
            QuizMode.BOOKMARK_REVIEW -> "Bookmarks Quiz"
            QuizMode.PRACTICE -> "Practice Quiz"
          }
          val chapterSuffix = if (selectedChapter != "ALL") " • $selectedChapter" else ""
          val config = QuizConfig(
            mode = mode,
            title = "$subjTitle $titlePrefix$chapterSuffix",
            subjects = selectedSubjects,
            chapter = selectedChapter,
            sourceTag = selectedSourceTag,
            filterMode = filterMode,
            questionCount = questionCountChoice,
            randomizeOrder = randomizeOrder,
            shuffleOptions = shuffleOptions,
            timeLimitSeconds = if (mode == QuizMode.TIMED_EXAM) examMinutesChoice * 60 else null,
          )
          scope.launch {
            runCatching { repository.startQuizSession(config) }
              .onSuccess { sessionId -> onSessionStarted(sessionId) }
              .onFailure { e -> startError = e.message ?: "Failed to create session" }
          }
        },
        enabled = availableCount > 0,
        modifier = Modifier
          .fillMaxWidth()
          .height(52.dp),
        shape = RoundedCornerShape(14.dp),
      ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
          text = if (mode == QuizMode.TIMED_EXAM) "Start Timed Examination" else "Start Practice Session",
          fontWeight = FontWeight.Bold,
        )
      }

      Spacer(Modifier.height(16.dp))
    }
  }
}

@Composable
private fun SectionBlock(
  title: String,
  content: @Composable () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurface,
    )
    content()
  }
}
