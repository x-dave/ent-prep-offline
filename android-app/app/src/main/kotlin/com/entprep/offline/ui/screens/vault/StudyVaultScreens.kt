package com.entprep.offline.ui.screens.vault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.data.repository.QuizConfig
import com.entprep.offline.data.repository.QuizMode
import com.entprep.offline.drm.ContentAssetEntry
import com.entprep.offline.drm.DrmGateState
import com.entprep.offline.drm.DrmManager
import com.entprep.offline.drm.ProtectedNoteDoc
import com.entprep.offline.drm.ProtectedPastPaperDoc
import com.entprep.offline.ui.components.EmptyStateBox
import com.entprep.offline.ui.components.PillTag
import com.entprep.offline.ui.components.SecureScreenEffect
import com.entprep.offline.ui.components.SubjectBadge
import com.entprep.offline.ui.components.formatBytes
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

private val vaultJson = Json { ignoreUnknownKeys = true }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyVaultHubScreen(
  drmManager: DrmManager,
  onBack: () -> Unit,
  onOpenAsset: (assetId: String, assetType: String, title: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val semantic = LocalSemanticColors.current
  val gateState by drmManager.gateState.collectAsState()
  val activated = gateState as? DrmGateState.Activated
  val assets = activated?.manifest?.assets?.filter { it.assetType != "mcqs" } ?: emptyList()

  var selectedType by remember { mutableStateOf("ALL") }
  val filtered = remember(assets, selectedType) {
    if (selectedType == "ALL") assets else assets.filter { it.assetType == selectedType }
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
            Text("Protected Study Vault", fontWeight = FontWeight.Bold)
            Text(
              text = "AES-256-GCM encrypted • FLAG_SECURE protected",
              style = MaterialTheme.typography.labelSmall,
              color = semantic.correct,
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
      ) {
        listOf(
          "ALL" to "All (${assets.size})",
          "pdfs" to "PDFs",
          "notes" to "Notes",
          "past_papers" to "Papers",
          "images" to "Diagrams",
        ).forEach { (key, label) ->
          FilterChip(
            selected = selectedType == key,
            onClick = { selectedType = key },
            label = { Text(label) },
          )
        }
      }

      if (filtered.isEmpty()) {
        EmptyStateBox(
          icon = Icons.Filled.Lock,
          title = "No protected materials in filter",
          subtitle = "Licensed PDFs, clinical notes, past papers, and reference diagrams decrypt on-demand inside this protected vault.",
        )
      } else {
        LazyColumn(
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(filtered, key = { it.assetId }) { asset ->
            VaultAssetCard(
              asset = asset,
              onClick = { onOpenAsset(asset.assetId, asset.assetType, asset.title) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun VaultAssetCard(
  asset: ContentAssetEntry,
  onClick: () -> Unit,
) {
  val icon = when (asset.assetType) {
    "pdfs" -> Icons.Filled.PictureAsPdf
    "notes" -> Icons.AutoMirrored.Filled.MenuBook
    "past_papers" -> Icons.AutoMirrored.Filled.Assignment
    else -> Icons.Filled.Image
  }
  val typeLabel = when (asset.assetType) {
    "pdfs" -> "PDF Pool"
    "notes" -> "Clinical Note"
    "past_papers" -> "Past Paper"
    else -> "Diagram"
  }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(28.dp),
      )
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = asset.title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SubjectBadge(asset.subject)
          PillTag(text = typeLabel)
          PillTag(text = formatBytes(asset.plaintextSize))
        }
      }
      Icon(
        imageVector = Icons.Filled.Security,
        contentDescription = "AES-256-GCM encrypted",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtectedAssetViewerScreen(
  repository: EntRepository,
  assetId: String,
  assetType: String,
  title: String,
  onBack: () -> Unit,
  onLaunchQuizSession: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  SecureScreenEffect(enabled = true)
  val drmManager = repository.drmManager

  when (assetType) {
    "pdfs" -> ProtectedPdfViewer(drmManager, assetId, title, onBack, modifier)
    "images" -> ProtectedImageViewer(drmManager, assetId, title, onBack, modifier)
    "notes" -> ProtectedNoteViewer(drmManager, assetId, title, onBack, modifier)
    else -> ProtectedPastPaperViewer(repository, assetId, title, onBack, onLaunchQuizSession, modifier)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtectedNoteViewer(
  drmManager: DrmManager,
  assetId: String,
  title: String,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var doc by remember { mutableStateOf<ProtectedNoteDoc?>(null) }
  var error by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(assetId) {
    runCatching {
      val (_, bytes) = drmManager.decryptProtectedAssetBytes(assetId)
      vaultJson.decodeFromString(ProtectedNoteDoc.serializer(), bytes.toString(Charsets.UTF_8))
    }
      .onSuccess { doc = it }
      .onFailure { error = it.message }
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
        title = { Text(doc?.title ?: title, maxLines = 1) },
      )
    },
  ) { innerPadding ->
    val d = doc
    when {
      error != null -> ErrorBox(error!!, Modifier.padding(innerPadding))
      d == null -> LoadingBox(Modifier.padding(innerPadding))
      else -> Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .verticalScroll(rememberScrollState())
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          SubjectBadge(d.subject)
          PillTag(text = d.chapter)
          PillTag(text = "FLAG_SECURE Protected")
        }
        Text(text = d.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        d.sections.forEach { sec ->
          Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(sec.heading, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              Text(sec.body, style = MaterialTheme.typography.bodyMedium)
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtectedPastPaperViewer(
  repository: EntRepository,
  assetId: String,
  title: String,
  onBack: () -> Unit,
  onLaunchQuizSession: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val scope = rememberCoroutineScope()
  var paper by remember { mutableStateOf<ProtectedPastPaperDoc?>(null) }
  var error by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(assetId) {
    runCatching {
      val (_, bytes) = repository.drmManager.decryptProtectedAssetBytes(assetId)
      vaultJson.decodeFromString(ProtectedPastPaperDoc.serializer(), bytes.toString(Charsets.UTF_8))
    }
      .onSuccess { paper = it }
      .onFailure { error = it.message }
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
        title = { Text(paper?.title ?: title, maxLines = 1) },
      )
    },
  ) { innerPadding ->
    val p = paper
    when {
      error != null -> ErrorBox(error!!, Modifier.padding(innerPadding))
      p == null -> LoadingBox(Modifier.padding(innerPadding))
      else -> LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        item {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SubjectBadge(if (p.subject == "ALL") "Ear+Nose+Throat" else p.subject)
            PillTag(text = p.examTag)
            PillTag(text = "${p.items.size} Qs • ${p.recommendedMinutes} min")
          }
        }
        item {
          Button(
            onClick = {
              scope.launch {
                val sid = repository.startQuizSession(
                  QuizConfig(
                    mode = QuizMode.TIMED_EXAM,
                    title = p.title,
                    subjects = if (p.subject == "ALL") emptyList() else listOf(p.subject),
                    sourceTag = if (p.examTag in listOf("IMDC", "HBS", "UHS")) p.examTag else "ALL",
                    questionCount = p.items.size,
                    timeLimitSeconds = p.recommendedMinutes * 60,
                  )
                )
                onLaunchQuizSession(sid)
              }
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Start Timed Mock from Past Paper")
          }
        }
        items(p.items, key = { it.questionId }) { item ->
          Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "Q${item.number} (${item.questionId}) • ${item.chapter}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(text = item.stem, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
              item.options.forEachIndexed { idx, opt ->
                val prefix = ('a'.code + idx).toChar()
                Text(
                  text = "$prefix) $opt",
                  style = MaterialTheme.typography.bodySmall,
                  fontWeight = if (idx in item.correctIndices) FontWeight.Bold else FontWeight.Normal,
                )
              }
              Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(8.dp),
              ) {
                Text(
                  text = "Verified Answer ${item.answerLabel}: ${item.explanation}",
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(8.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtectedImageViewer(
  drmManager: DrmManager,
  assetId: String,
  title: String,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var bitmap by remember { mutableStateOf<Bitmap?>(null) }
  var error by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(assetId) {
    runCatching {
      val (_, bytes) = drmManager.decryptProtectedAssetBytes(assetId)
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Invalid image payload")
    }
      .onSuccess { bitmap = it }
      .onFailure { error = it.message }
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
        title = { Text(title, maxLines = 1) },
      )
    },
  ) { innerPadding ->
    when {
      error != null -> ErrorBox(error!!, Modifier.padding(innerPadding))
      bitmap == null -> LoadingBox(Modifier.padding(innerPadding))
      else -> Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        PillTag(text = "In-Memory AES-256-GCM Decrypted • FLAG_SECURE")
        Spacer(Modifier.height(10.dp))
        Image(
          bitmap = bitmap!!.asImageBitmap(),
          contentDescription = title,
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtectedPdfViewer(
  drmManager: DrmManager,
  assetId: String,
  title: String,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var tempFile by remember { mutableStateOf<File?>(null) }
  var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
  var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
  var pageCount by remember { mutableIntStateOf(0) }
  var currentPage by remember { mutableIntStateOf(0) }
  var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
  var error by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(assetId) {
    runCatching {
      val (_, f, fd) = drmManager.openProtectedPdfDescriptor(assetId)
      val r = PdfRenderer(fd)
      Triple(f, fd, r)
    }.onSuccess { (f, fd, r) ->
      tempFile = f
      pfd = fd
      renderer = r
      pageCount = r.pageCount
      currentPage = 0
    }.onFailure { err ->
      error = err.message ?: "Unable to decrypt PDF"
    }
  }

  LaunchedEffect(renderer, currentPage) {
    val r = renderer ?: return@LaunchedEffect
    if (currentPage !in 0 until r.pageCount) return@LaunchedEffect
    pageBitmap = withContext(Dispatchers.IO) {
      r.openPage(currentPage).use { page ->
        val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bmp
      }
    }
  }

  DisposableEffect(assetId) {
    onDispose {
      runCatching { renderer?.close() }
      runCatching { pfd?.close() }
      drmManager.wipeDecryptedTempFile(tempFile)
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
            Text(title, maxLines = 1)
            if (pageCount > 0) {
              Text(
                text = "Page ${currentPage + 1} of $pageCount • FLAG_SECURE",
                style = MaterialTheme.typography.labelSmall,
              )
            }
          }
        },
      )
    },
    bottomBar = {
      if (pageCount > 0) {
        Surface(tonalElevation = 3.dp) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            OutlinedButton(
              enabled = currentPage > 0,
              onClick = { currentPage -= 1 },
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Prev Page")
            }
            OutlinedButton(
              enabled = currentPage < pageCount - 1,
              onClick = { currentPage += 1 },
            ) {
              Text("Next Page")
              Spacer(Modifier.width(6.dp))
              Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
            }
          }
        }
      }
    },
  ) { innerPadding ->
    when {
      error != null -> ErrorBox(error!!, Modifier.padding(innerPadding))
      pageBitmap == null -> LoadingBox(Modifier.padding(innerPadding))
      else -> Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(8.dp),
        contentAlignment = Alignment.Center,
      ) {
        Image(
          bitmap = pageBitmap!!.asImageBitmap(),
          contentDescription = "Protected PDF page",
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

@Composable
private fun LoadingBox(modifier: Modifier = Modifier) {
  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    CircularProgressIndicator()
  }
}

@Composable
private fun ErrorBox(message: String, modifier: Modifier = Modifier) {
  Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
    Text(text = message, color = MaterialTheme.colorScheme.error)
  }
}
