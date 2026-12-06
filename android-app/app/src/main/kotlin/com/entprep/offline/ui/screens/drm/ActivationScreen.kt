package com.entprep.offline.ui.screens.drm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.entprep.offline.data.local.AppSettings
import com.entprep.offline.drm.DrmGateState
import com.entprep.offline.drm.DrmManager
import com.entprep.offline.drm.DrmPublicKeyConfig
import com.entprep.offline.drm.EntProductCatalog
import com.entprep.offline.drm.LicensePayload
import com.entprep.offline.drm.PinActivationCodec
import com.entprep.offline.drm.QrCodeCodec
import com.entprep.offline.ui.theme.LocalSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ActivationScreen(
  drmManager: DrmManager,
  lockedState: DrmGateState.Locked,
  onActivated: suspend () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val semantic = LocalSemanticColors.current
  val settings by drmManager.settingsFlow.collectAsState(initial = AppSettings())

  var selectedProduct by remember { mutableStateOf(EntProductCatalog.COMPLETE) }
  var studentName by remember { mutableStateOf("") }
  var studentContact by remember { mutableStateOf("") }
  var paymentReference by remember { mutableStateOf("") }
  var isReplacement by remember { mutableStateOf(false) }
  var enteredPin by remember { mutableStateOf("") }
  var pinEpoch by remember(settings.highestActivatedEpoch) {
    mutableIntStateOf(maxOf(1, settings.highestActivatedEpoch))
  }
  val shortRequestCode = remember(lockedState.identity.deviceId, selectedProduct, pinEpoch) {
    PinActivationCodec.formatShortRequestCode(
      deviceId = lockedState.identity.deviceId,
      product = selectedProduct,
      epoch = pinEpoch,
    )
  }

  var generatedReq by remember(lockedState.identity.deviceId) {
    mutableStateOf(
      lockedState.initialRequest ?: drmManager.generateFreshActivationRequest(selectedProduct)
    )
  }
  var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(generatedReq.qrPayload) {
    qrBitmap = withContext(Dispatchers.Default) {
      runCatching { QrCodeCodec.encodeQrBitmap(generatedReq.qrPayload, 560) }.getOrNull()
    }
  }

  var pastedLicense by remember { mutableStateOf("") }
  var pickedLicUri by remember { mutableStateOf<Uri?>(null) }
  var pickedPackUri by remember { mutableStateOf<Uri?>(null) }
  var verifiedLicPreview by remember { mutableStateOf<LicensePayload?>(null) }
  var isBusy by remember { mutableStateOf(false) }
  var statusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

  fun regenerateRequest() {
    generatedReq = drmManager.generateFreshActivationRequest(
      product = selectedProduct,
      customerName = studentName,
      customerContact = studentContact,
      paymentReference = paymentReference,
      isReplacement = isReplacement,
    )
    statusBanner = false to "Generated signed Activation Request ${generatedReq.requestId}"
  }

  fun shareJsonViaApps() {
    runCatching {
      val shareUri = drmManager.createShareableRequestJsonUri(generatedReq)
      val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, shareUri)
        putExtra(
          Intent.EXTRA_TEXT,
          "ENT Prep Offline Activation Request\nRequest ID: ${generatedReq.requestId}\n" +
            "Product: ${generatedReq.productId}\nDevice ID: ${generatedReq.deviceId}\n\n" +
            "Token:\n${generatedReq.compactToken}",
        )
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      context.startActivity(Intent.createChooser(intent, "Share Activation Request (WhatsApp / Email / File)"))
    }.onFailure { err ->
      statusBanner = true to "Unable to open share sheet: ${err.message}"
    }
  }

  fun shareQrViaApps() {
    val bmp = qrBitmap ?: return
    runCatching {
      val qrUri = drmManager.createShareableRequestQrUri(generatedReq, bmp)
      val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, qrUri)
        putExtra(
          Intent.EXTRA_TEXT,
          "ENT Prep Activation QR (${generatedReq.requestId} • ${generatedReq.productId})",
        )
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      context.startActivity(Intent.createChooser(intent, "Share Activation QR via WhatsApp / Apps"))
    }.onFailure { err ->
      statusBanner = true to "Unable to share QR image: ${err.message}"
    }
  }

  fun shareShortCodeViaApps() {
    runCatching {
      val text = buildString {
        appendLine("ENT Prep Activation Request (NayaPay 03183515739)")
        appendLine("Device Code: $shortRequestCode")
        appendLine("Product: ${selectedProduct.displayName}")
        if (studentName.isNotBlank()) appendLine("Name: ${studentName.trim()}")
        if (paymentReference.isNotBlank()) appendLine("Payment Ref: ${paymentReference.trim()}")
        append("Please verify my NayaPay payment receipt and send my 6-digit activation code.")
      }
      val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
      }
      context.startActivity(Intent.createChooser(intent, "Send Device Code & Receipt via WhatsApp"))
    }.onFailure { err ->
      statusBanner = true to "Unable to open share sheet: ${err.message}"
    }
  }

  val saveRequestLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching { drmManager.exportActivationRequestToUri(uri, generatedReq) }
          .onSuccess { statusBanner = false to "Exported ${generatedReq.requestId}.json successfully." }
          .onFailure { err -> statusBanner = true to (err.message ?: "Export failed") }
      }
    }
  }

  val pickBundleLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        isBusy = true
        statusBanner = null
        runCatching { drmManager.activateWithBundleUri(uri) }
          .onSuccess { onActivated() }
          .onFailure { err -> statusBanner = true to (err.message ?: "Bundle activation failed.") }
        isBusy = false
      }
    }
  }

  val pickLicenseFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching {
          val txt = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Cannot read selected license file")
          val verified = drmManager.verifyLicensePrecheck(txt)
          pickedLicUri = uri
          pastedLicense = txt
          verifiedLicPreview = verified
        }.onSuccess {
          statusBanner = false to "Ed25519 signature & device binding VERIFIED for ${verifiedLicPreview?.customerName}!"
        }.onFailure { err ->
          verifiedLicPreview = null
          statusBanner = true to (err.message ?: "Invalid license file")
        }
      }
    }
  }

  val pickLicenseQrImageLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching {
          val qrText = drmManager.decodeLicenseQrImageUri(uri)
          val verified = drmManager.verifyLicensePrecheck(qrText)
          pastedLicense = qrText
          pickedLicUri = null
          verifiedLicPreview = verified
        }.onSuccess {
          statusBanner = false to "Decoded License QR & verified Ed25519 signature for ${verifiedLicPreview?.customerName}!"
        }.onFailure { err ->
          verifiedLicPreview = null
          statusBanner = true to (err.message ?: "QR license decode/verify failed")
        }
      }
    }
  }

  val pickPackLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      pickedPackUri = uri
      statusBanner = false to "Encrypted content pack selected."
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
      ) {
        Column(modifier = Modifier.padding(18.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Filled.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = "Offline Activation Required",
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
          Spacer(Modifier.height(6.dp))
          Text(
            text = "One-time purchase • Device-bound Android Keystore keys • Zero internet required after activation.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
    }

    (statusBanner ?: lockedState.errorReason?.let { true to it })?.let { (isErr, msg) ->
      item {
        Surface(
          color = if (isErr) semantic.wrongContainer else semantic.correctContainer,
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, if (isErr) semantic.wrong else semantic.correct),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = if (isErr) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
              contentDescription = null,
              tint = if (isErr) semantic.wrong else semantic.correct,
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = msg,
              style = MaterialTheme.typography.bodyMedium,
              color = if (isErr) semantic.wrong else semantic.correct,
            )
          }
        }
      }
    }

    // Payment Details Card (NayaPay 03183515739)
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Filled.AccountBalanceWallet,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Where to Pay",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column {
                Text(
                  text = "NayaPay Account",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "03183515739",
                  style = MaterialTheme.typography.titleLarge,
                  fontWeight = FontWeight.Bold,
                  fontFamily = FontFamily.Monospace,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              FilledTonalButton(
                onClick = {
                  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                  cm.setPrimaryClip(ClipData.newPlainText("NayaPay Account", "03183515739"))
                  statusBanner = false to "Copied NayaPay account number 03183515739"
                },
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy")
              }
            }
          }

          Text(
            text = "Send your payment to NayaPay account 03183515739 and send your payment receipt along with your activation request to 03183515739.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }
      }
    }

    // Quick 6-Digit Activation Card (No File Transfer Needed)
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Password, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Activate with 6-Digit Code",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }
          Text(
            text = "Send your Short Device Code below with your NayaPay payment receipt to 03183515739, then enter the 6-digit code from Admin.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Text("Select Product Module", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            EntProductCatalog.entries.forEach { prod ->
              FilterChip(
                selected = selectedProduct == prod,
                onClick = {
                  selectedProduct = prod
                  regenerateRequest()
                },
                label = { Text(prod.productId) },
              )
            }
          }

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Your Short Device Code (Epoch #$pinEpoch)",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = shortRequestCode,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  fontFamily = FontFamily.Monospace,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Spacer(Modifier.width(8.dp))
              FilledTonalButton(
                onClick = {
                  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                  cm.setPrimaryClip(ClipData.newPlainText("ENT Prep Device Code", shortRequestCode))
                  statusBanner = false to "Copied Short Device Code $shortRequestCode"
                },
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy")
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButtonOrSwitchEpochRow(
              epoch = pinEpoch,
              minEpoch = maxOf(1, settings.highestActivatedEpoch),
              onEpochChange = { pinEpoch = it },
            )
            OutlinedButton(onClick = { shareShortCodeViaApps() }) {
              Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Share Code")
            }
          }

          OutlinedTextField(
            value = enteredPin,
            onValueChange = { input ->
              enteredPin = input.filter { it.isDigit() }.take(6)
            },
            label = { Text("Enter 6-Digit Activation Code") },
            placeholder = { Text("e.g. 482913") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
          )

          Button(
            onClick = {
              scope.launch {
                isBusy = true
                statusBanner = null
                runCatching {
                  drmManager.activateWithPinCode(
                    pinCode = enteredPin,
                    product = selectedProduct,
                    epoch = pinEpoch,
                    customerName = studentName,
                    paymentReference = paymentReference,
                  )
                }
                  .onSuccess { onActivated() }
                  .onFailure { err -> statusBanner = true to (err.message ?: "6-digit activation failed.") }
                isBusy = false
              }
            },
            enabled = !isBusy && enteredPin.length == 6,
            modifier = Modifier
              .fillMaxWidth()
              .height(50.dp),
            shape = RoundedCornerShape(12.dp),
          ) {
            if (isBusy) {
              CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
              Spacer(Modifier.width(8.dp))
              Text("Verifying 6-Digit Code & Decrypting...")
            } else {
              Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Activate with 6-Digit Code", fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }

    // Step 1: Request Configuration, QR Code, JSON Export & WhatsApp Share
    item {
      val id = lockedState.identity
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Step 1: Activation Request & QR Code",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }

          Text("Select Product Module", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            EntProductCatalog.entries.forEach { prod ->
              FilterChip(
                selected = selectedProduct == prod,
                onClick = {
                  selectedProduct = prod
                  regenerateRequest()
                },
                label = { Text(prod.productId) },
              )
            }
          }

          OutlinedTextField(
            value = studentName,
            onValueChange = { studentName = it },
            label = { Text("Student Name (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = studentContact,
              onValueChange = { studentContact = it },
              label = { Text("Email / WhatsApp") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = paymentReference,
              onValueChange = { paymentReference = it },
              label = { Text("Payment Ref #") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Device replacement transfer?", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
              Switch(
                checked = isReplacement,
                onCheckedChange = {
                  isReplacement = it
                  regenerateRequest()
                },
              )
              Spacer(Modifier.width(8.dp))
              OutlinedButton(onClick = { regenerateRequest() }) {
                Text("Refresh Request")
              }
            }
          }

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text("Request ID: ${generatedReq.requestId}", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
              Text("Product: ${generatedReq.productId}  •  Pack: ${generatedReq.contentPackageId}", style = MaterialTheme.typography.labelSmall)
              Text("App v${generatedReq.appVersion}  •  Device: ${id.deviceId}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
              Text("Keystore: ${if (id.isHardwareBacked) "TEE/StrongBox Hardware Keypair" else "Android Keystore Active"}", style = MaterialTheme.typography.labelSmall)
            }
          }

          // Scannable QR Code Preview
          qrBitmap?.let { bmp ->
            Column(
              modifier = Modifier.fillMaxWidth(),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Box(
                modifier = Modifier
                  .background(Color.White, RoundedCornerShape(14.dp))
                  .padding(10.dp),
              ) {
                Image(
                  bitmap = bmp.asImageBitmap(),
                  contentDescription = "Activation Request QR Code",
                  modifier = Modifier.size(210.dp),
                )
              }
              Spacer(Modifier.height(4.dp))
              Text(
                text = "Scan or share QR / JSON request with admin",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { shareJsonViaApps() },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Share via WhatsApp / JSON")
            }
            OutlinedButton(
              onClick = { shareQrViaApps() },
            ) {
              Icon(Icons.Filled.QrCode, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Share QR")
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { saveRequestLauncher.launch("entprep_request_${generatedReq.requestId}.json") },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Export Request .json")
            }
            OutlinedButton(
              onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ENT Prep Activation Request", generatedReq.compactToken))
                statusBanner = false to "Copied ENTREQ1 token (${generatedReq.requestId})."
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Copy Token")
            }
          }
        }
      }
    }

    // Step 2A: Quick 1-File Bundle Import
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Step 2A: One-Tap .entbundle Activation",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }
          Text(
            text = "Import the `.entbundle` received from your admin to verify the Ed25519 signature, unwrap your unique CEK, decrypt MCQs/PDFs/notes/papers/diagrams, and unlock immediately offline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = { pickBundleLauncher.launch(arrayOf("*/*")) },
            enabled = !isBusy,
            modifier = Modifier
              .fillMaxWidth()
              .height(50.dp),
            shape = RoundedCornerShape(12.dp),
          ) {
            if (isBusy) {
              CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
              Spacer(Modifier.width(8.dp))
              Text("Verifying Signature & Decrypting...")
            } else {
              Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Select .entbundle & Unlock Offline", fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }

    // Step 2B: Import Signed License (.entlic / .json / QR PNG / Token) + .entpack
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Step 2B: Import Signed License File, QR Image, or Token",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
          )
          verifiedLicPreview?.let { v ->
            Surface(
              color = semantic.correctContainer,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "Verified License: ${v.licenseId} (${v.customerName} • ${v.purchasedSubjects.joinToString(", ")})",
                style = MaterialTheme.typography.bodySmall,
                color = semantic.correct,
                modifier = Modifier.padding(10.dp),
              )
            }
          }
          OutlinedTextField(
            value = pastedLicense,
            onValueChange = {
              pastedLicense = it
              verifiedLicPreview = null
              if (it.isNotBlank()) pickedLicUri = null
            },
            label = { Text("Paste ENTLIC1 / ENTLICZ1 Token or Signed License JSON") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { pickLicenseFileLauncher.launch(arrayOf("*/*")) },
              modifier = Modifier.weight(1f),
            ) {
              Text(if (pickedLicUri != null) "License Loaded" else "Pick .entlic File")
            }
            OutlinedButton(
              onClick = { pickLicenseQrImageLauncher.launch(arrayOf("image/*")) },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Scan QR Image")
            }
          }
          OutlinedButton(
            onClick = { pickPackLauncher.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(if (pickedPackUri != null) "Content Pack (.entpack) Ready" else "Select Encrypted Content Pack (.entpack)")
          }
          HorizontalDivider()
          Button(
            onClick = {
              val packUri = pickedPackUri
              if (packUri == null || (pastedLicense.isBlank() && pickedLicUri == null)) {
                statusBanner = true to "Import a valid license AND select your .entpack (or tap Verify Replacement Vault if .entpack already exists)."
                return@Button
              }
              scope.launch {
                isBusy = true
                statusBanner = null
                runCatching {
                  drmManager.activateWithLicenseAndPackUris(
                    licenseRawOrUri = pastedLicense.takeIf { it.isNotBlank() } to pickedLicUri,
                    packUri = packUri,
                  )
                }
                  .onSuccess { onActivated() }
                  .onFailure { err -> statusBanner = true to (err.message ?: "Activation failed.") }
                isBusy = false
              }
            },
            enabled = !isBusy && pickedPackUri != null && (pastedLicense.isNotBlank() || pickedLicUri != null),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Verify Ed25519 License & Unlock Material")
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Filled.Security,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text = "Ed25519 Public Key FP: ${DrmPublicKeyConfig.ED25519_PUBLIC_KEY_FINGERPRINT} • Zero Private Keys in APK",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun TextButtonOrSwitchEpochRow(
  epoch: Int,
  minEpoch: Int,
  onEpochChange: (Int) -> Unit,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(
      text = "Epoch #$epoch",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TextButton(
      onClick = { onEpochChange((epoch - 1).coerceAtLeast(minEpoch)) },
      enabled = epoch > minEpoch,
    ) {
      Text("-")
    }
    TextButton(
      onClick = { onEpochChange((epoch + 1).coerceAtMost(99)) },
    ) {
      Text("+")
    }
  }
}
