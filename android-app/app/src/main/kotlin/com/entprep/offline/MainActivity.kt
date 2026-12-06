package com.entprep.offline

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.data.local.DatabaseInitResult
import com.entprep.offline.drm.DrmGateState
import com.entprep.offline.ui.screens.drm.ActivationScreen
import com.entprep.offline.ui.theme.ENTPrepTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val repository = (application as EntPrepApplication).repository

    enableEdgeToEdge()
    setContent {
      val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
      val gateState by repository.drmManager.gateState.collectAsState()
      val initResult by repository.initResult.collectAsState()
      val scope = rememberCoroutineScope()

      LaunchedEffect(Unit) {
        val drmState = repository.drmManager.verifyStoredActivation()
        if (drmState is DrmGateState.Activated) {
          repository.initializeDatabase(expectedSubjects = drmState.license.purchasedSubjects)
        }
      }

      ENTPrepTheme(themeMode = settings.themeMode) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          when (val g = gateState) {
            DrmGateState.Loading -> InitializingSplash()
            is DrmGateState.Locked -> ActivationScreen(
              drmManager = repository.drmManager,
              lockedState = g,
              onActivated = {
                val active = repository.drmManager.gateState.value as? DrmGateState.Activated
                repository.initializeDatabase(expectedSubjects = active?.license?.purchasedSubjects)
              },
              modifier = Modifier.safeDrawingPadding(),
            )
            is DrmGateState.Activated -> {
              when (val dbState = initResult) {
                null, is DatabaseInitResult.AwaitingActivation -> InitializingSplash()
                is DatabaseInitResult.VerificationFailed -> VerificationErrorScreen(
                  message = dbState.message,
                  onRetry = {
                    scope.launch {
                      repository.initializeDatabase(
                        forceRecheckOnly = true,
                        expectedSubjects = g.license.purchasedSubjects,
                      )
                    }
                  },
                )
                is DatabaseInitResult.Ready -> MainNavigation(repository = repository)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun InitializingSplash() {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    CircularProgressIndicator()
    Spacer(Modifier.height(16.dp))
    Text(
      text = "Verifying Offline DRM & SQLCipher Vault...",
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = "Checking Ed25519 license signature & Keystore binding",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun VerificationErrorScreen(
  message: String,
  onRetry: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Text(
      text = "Encrypted Database Verification Failed",
      style = MaterialTheme.typography.titleLarge,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.error,
    )
    Spacer(Modifier.height(10.dp))
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = onRetry) {
      Text("Retry Verification")
    }
  }
}
