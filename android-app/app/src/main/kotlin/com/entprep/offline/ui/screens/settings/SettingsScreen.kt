package com.entprep.offline.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.backup.RestoreSummary
import com.entprep.offline.data.importer.ImportBankSummary
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.data.local.DatabaseInitResult
import com.entprep.offline.data.local.ThemeMode
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.StorageDiagnostics
import com.entprep.offline.ui.components.formatBytes
import com.entprep.offline.ui.components.formatTimestampShort
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  repository: EntRepository,
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current
  val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
  val initResult by repository.initResult.collectAsState()

  var diagnostics by remember { mutableStateOf<StorageDiagnostics?>(null) }
  var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // isError to msg
  var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
  var restoreSummaryDialog by remember { mutableStateOf<RestoreSummary?>(null) }
  var importSummaryDialog by remember { mutableStateOf<ImportBankSummary?>(null) }
  var showJsonSchemaHelp by remember { mutableStateOf(false) }

  fun refreshDiagnostics() {
    scope.launch {
      diagnostics = repository.getStorageDiagnostics()
    }
  }

  LaunchedEffect(initResult) {
    refreshDiagnostics()
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching { repository.exportBackupToUri(uri) }
          .onSuccess { count ->
            statusBanner = false to "Local JSON backup saved ($count study/history records)."
          }
          .onFailure { err ->
            statusBanner = true to "Backup export failed: ${err.message}"
          }
      }
    }
  }

  val restoreBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      pendingRestoreUri = uri
    }
  }

  val importBankLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching { repository.importJsonBankFromUri(uri) }
          .onSuccess { summary ->
            importSummaryDialog = summary
            refreshDiagnostics()
          }
          .onFailure { err ->
            statusBanner = true to "JSON import failed: ${err.message}"
          }
      }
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
          text = "Settings & Local Storage",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "Offline backups, local JSON imports, and Room SQLite diagnostics",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    statusBanner?.let { (isErr, msg) ->
      item {
        Surface(
          color = if (isErr) semantic.wrongContainer else semantic.correctContainer,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, if (isErr) semantic.wrong else semantic.correct),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = msg,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isErr) semantic.wrong else semantic.correct,
            modifier = Modifier.padding(12.dp),
          )
        }
      }
    }

    // 100% Offline Privacy Guarantee Card
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = semantic.correctContainer),
        border = BorderStroke(1.dp, semantic.correct),
      ) {
        Column(modifier = Modifier.padding(16.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Security, contentDescription = null, tint = semantic.correct)
            Spacer(Modifier.width(8.dp))
            Text(
              text = "100% Local & Private Storage Guarantee",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = semantic.correct,
            )
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = "• Zero INTERNET / network permissions in app manifest\n• Zero cloud databases, Firebase, Supabase, or telemetry\n• Zero login or account required\n• All 1,434 MCQs, explanations, quizzes, streaks, and notes remain exclusively on this device",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }

    // Theme & Study Preferences
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Appearance & Quiz Preferences",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )

          Text("App Theme", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
              ThemeMode.SYSTEM to "System",
              ThemeMode.LIGHT to "Light",
              ThemeMode.DARK to "Dark",
            ).forEach { (mode, label) ->
              FilterChip(
                selected = settings.themeMode == mode,
                onClick = { scope.launch { repository.updateThemeMode(mode) } },
                label = { Text(label) },
              )
            }
          }

          HorizontalDivider()

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Instant Feedback in Practice", style = MaterialTheme.typography.titleSmall)
              Text(
                "Grade single-select MCQs immediately upon tap",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = settings.instantFeedbackInPractice,
              onCheckedChange = { enabled ->
                scope.launch { repository.updateInstantFeedback(enabled) }
              },
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Shuffle Answer Options", style = MaterialTheme.typography.titleSmall)
              Text(
                "Preserves order on \"All/Both of the above\" questions",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = settings.shuffleOptionsInQuiz,
              onCheckedChange = { enabled ->
                scope.launch { repository.updateShuffleOptions(enabled) }
              },
            )
          }

          HorizontalDivider()

          Text("Default Timed Exam Length", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(25, 50, 75, 100, 150).forEach { cnt ->
              FilterChip(
                selected = settings.defaultExamQuestionCount == cnt,
                onClick = {
                  scope.launch {
                    repository.updateDefaultExamConfig(cnt, settings.defaultExamDurationMinutes)
                  }
                },
                label = { Text("$cnt Qs") },
              )
            }
          }
          Text("Default Timed Exam Duration", style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(20, 30, 45, 60, 90).forEach { mins ->
              FilterChip(
                selected = settings.defaultExamDurationMinutes == mins,
                onClick = {
                  scope.launch {
                    repository.updateDefaultExamConfig(settings.defaultExamQuestionCount, mins)
                  }
                },
                label = { Text("$mins min") },
              )
            }
          }
        }
      }
    }

    // Local Backup & Restore (SAF)
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "Local Backup & Restore",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "Export or restore bookmarks, personal notes, incorrect bank, quiz history, streaks, settings, and imported banks as a local JSON file.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
              onClick = {
                val filename = "ent_prep_backup_${LocalDate.now()}.json"
                exportBackupLauncher.launch(filename)
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Save Backup")
            }
            OutlinedButton(
              onClick = {
                restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Restore File")
            }
          }
        }
      }
    }

    // Local JSON Question Bank Expansion (Android File Picker)
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Import Local JSON Question Bank",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = { showJsonSchemaHelp = true }) {
              Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Format")
            }
          }
          Text(
            text = "Add new subjects and MCQs from any local JSON file on your device via Android's file picker. Imported questions are persisted in Room SQLite.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = {
              importBankLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Choose JSON File to Import")
          }
        }
      }
    }

    // Room SQLite Storage Diagnostics
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Room SQLite Storage Diagnostics",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }

          diagnostics?.let { d ->
            Text(
              text = "Ear: ${d.earCount} / 437 • Nose: ${d.noseCount} / 382 • Throat: ${d.throatCount} / 615",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "Bundled Verified: ${d.totalBundledCount} / 1,434 • Custom Imported: ${d.customImportedCount} • Total in Room: ${d.totalAllCount}",
              style = MaterialTheme.typography.bodySmall,
            )
            Text(
              text = "SQLite Size: ${formatBytes(d.databaseSizeBytes)}",
              style = MaterialTheme.typography.bodySmall,
            )
            Text(
              text = "DB Path: ${d.databaseFilePath}",
              style = MaterialTheme.typography.labelSmall,
              fontFamily = FontFamily.Monospace,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          if (settings.firstInstallVerified) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Filled.Verified,
                contentDescription = null,
                tint = semantic.correct,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "First-install DB verified at ${formatTimestampShort(settings.firstVerifiedAtMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = semantic.correct,
              )
            }
          }

          if (initResult is DatabaseInitResult.VerificationFailed) {
            Text(
              text = "Verification error: ${(initResult as DatabaseInitResult.VerificationFailed).message}",
              style = MaterialTheme.typography.bodySmall,
              color = semantic.wrong,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Filled.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "Offline mode active",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            OutlinedButton(
              onClick = {
                scope.launch {
                  val res = repository.initializeDatabase(forceRecheckOnly = true)
                  refreshDiagnostics()
                  statusBanner = when (res) {
                    is DatabaseInitResult.Ready ->
                      false to "Verified: Ear=${res.earCount}, Nose=${res.noseCount}, Throat=${res.throatCount} (Total Bundled=${res.totalBundledCount})."
                    is DatabaseInitResult.VerificationFailed ->
                      true to res.message
                  }
                }
              },
            ) {
              Text("Re-verify DB")
            }
          }
        }
      }
    }

    item {
      Spacer(Modifier.height(16.dp))
    }
  }

  // Restore Confirmation Dialog
  pendingRestoreUri?.let { uri ->
    AlertDialog(
      onDismissRequest = { pendingRestoreUri = null },
      title = { Text("Restore Local Backup?") },
      text = {
        Text(
          "This merges saved bookmarks, notes, incorrect tracking, quiz sessions, daily streaks, and custom questions from the selected local JSON file into your Room database."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            pendingRestoreUri = null
            scope.launch {
              runCatching { repository.restoreBackupFromUri(uri) }
                .onSuccess { summary ->
                  restoreSummaryDialog = summary
                  refreshDiagnostics()
                }
                .onFailure { err ->
                  statusBanner = true to "Restore failed: ${err.message}"
                }
            }
          },
        ) {
          Text("Restore Now")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingRestoreUri = null }) {
          Text("Cancel")
        }
      },
    )
  }

  restoreSummaryDialog?.let { summary ->
    AlertDialog(
      onDismissRequest = { restoreSummaryDialog = null },
      title = { Text("Local Backup Restored") },
      text = {
        Text(
          "Bookmarks restored: ${summary.bookmarksRestored}\n" +
            "Incorrect records restored: ${summary.incorrectRestored}\n" +
            "Quiz sessions restored: ${summary.sessionsRestored}\n" +
            "Question attempts restored: ${summary.attemptsRestored}\n" +
            "Active streak days restored: ${summary.dailyDaysRestored}\n" +
            "Custom subjects/MCQs: ${summary.customSubjectsRestored} / ${summary.customQuestionsRestored}"
        )
      },
      confirmButton = {
        Button(onClick = { restoreSummaryDialog = null }) {
          Text("Done")
        }
      },
    )
  }

  importSummaryDialog?.let { summary ->
    AlertDialog(
      onDismissRequest = { importSummaryDialog = null },
      title = { Text("JSON Bank Imported Locally") },
      text = {
        Text(
          "File: ${summary.fileName}\n" +
            "Imported MCQs: ${summary.importedCount}\n" +
            "Skipped duplicates: ${summary.skippedDuplicates}\n" +
            "Subjects added: ${if (summary.subjectsAdded.isEmpty()) "Existing" else summary.subjectsAdded.joinToString(", ")}\n" +
            "Total MCQs now in Room SQLite: ${summary.totalQuestionsNow}"
        )
      },
      confirmButton = {
        Button(onClick = { importSummaryDialog = null }) {
          Text("OK")
        }
      },
    )
  }

  if (showJsonSchemaHelp) {
    AlertDialog(
      onDismissRequest = { showJsonSchemaHelp = false },
      title = { Text("Supported Local JSON Schema") },
      text = {
        Text(
          text = """
{
  "subject": "Head & Neck Oncology",
  "description": "Custom local ENT bank",
  "questions": [
    {
      "id": "HNO-001",
      "subject": "Head & Neck Oncology",
      "chapter": "Salivary Gland Tumors",
      "stem": "Most common benign parotid tumor?",
      "options": [
        "Pleomorphic adenoma",
        "Warthin tumor",
        "Mucoepidermoid carcinoma",
        "Adenoid cystic carcinoma"
      ],
      "correct_indices": [0],
      "explanation": "Pleomorphic adenoma accounts for ~80% of benign parotid neoplasms."
    }
  ]
}
          """.trimIndent(),
          style = MaterialTheme.typography.bodySmall,
          fontFamily = FontFamily.Monospace,
        )
      },
      confirmButton = {
        Button(onClick = { showJsonSchemaHelp = false }) {
          Text("Close")
        }
      },
    )
  }
}
