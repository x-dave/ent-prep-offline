package com.entprep.offline.drm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import com.entprep.offline.data.local.DatabaseInitResult
import com.entprep.offline.data.local.DatabaseInitializer
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipInputStream

class DrmManager(
  private val context: Context,
  private val database: EntDatabase,
  private val initializer: DatabaseInitializer,
  private val settingsRepo: SettingsRepository,
  private val cryptoProvider: DeviceCryptoProvider = AndroidKeystoreCryptoProvider(context.applicationContext),
  private val ed25519PublicKeyRawB64: String = DrmPublicKeyConfig.ED25519_PUBLIC_KEY_RAW_B64,
) {
  companion object {
    private val json = Json {
      ignoreUnknownKeys = true
      prettyPrint = true
    }
  }

  private val mutex = Mutex()
  private val drmDir: File get() = File(context.filesDir, "drm").apply { mkdirs() }
  private val contentDir: File get() = File(drmDir, "content").apply { mkdirs() }
  private val renderTmpDir: File get() = File(context.noBackupFilesDir, "drm_render").apply { mkdirs() }

  private val licenseFile: File get() = File(drmDir, "active_license.entlic")
  private val sealedCekFile: File get() = File(drmDir, "sealed_cek.json")
  private val vaultManifestFile: File get() = File(drmDir, "vault_manifest.json")

  private val _gateState = MutableStateFlow<DrmGateState>(DrmGateState.Loading)
  val gateState: StateFlow<DrmGateState> = _gateState.asStateFlow()

  private fun buildLockedState(errorReason: String? = null): DrmGateState.Locked {
    val identity = cryptoProvider.getOrCreateDeviceIdentity()
    val initialReq = cryptoProvider.generateActivationRequest()
    return DrmGateState.Locked(
      identity = identity,
      requestToken = initialReq.compactToken,
      initialRequest = initialReq,
      errorReason = errorReason,
    )
  }

  fun generateFreshActivationRequest(
    product: EntProductCatalog = EntProductCatalog.COMPLETE,
    customerName: String = "",
    customerContact: String = "",
    paymentReference: String = "",
    isReplacement: Boolean = false,
  ): GeneratedActivationRequest = cryptoProvider.generateActivationRequest(
    product = product,
    customerName = customerName,
    customerContact = customerContact,
    paymentReference = paymentReference,
    isReplacement = isReplacement,
  )

  suspend fun exportActivationRequestToUri(
    uri: Uri,
    request: GeneratedActivationRequest = generateFreshActivationRequest(),
  ): GeneratedActivationRequest = withContext(Dispatchers.IO) {
    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(request.prettyJson) }
      ?: error("Unable to open destination file for activation request")
    request
  }

  fun createShareableRequestJsonUri(request: GeneratedActivationRequest): Uri {
    val shareDir = File(context.cacheDir, "shared_requests").apply { mkdirs() }
    val outFile = File(shareDir, "entprep_request_${request.requestId}.json")
    outFile.writeText(request.prettyJson, Charsets.UTF_8)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
  }

  fun createShareableRequestQrUri(request: GeneratedActivationRequest, qrBitmap: Bitmap): Uri {
    val shareDir = File(context.cacheDir, "shared_requests").apply { mkdirs() }
    val outFile = File(shareDir, "entprep_qr_${request.requestId}.png")
    outFile.outputStream().use { qrBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
  }

  suspend fun decodeLicenseQrImageUri(uri: Uri): String = withContext(Dispatchers.IO) {
    val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
      ?: error("Unable to open selected QR image")
    QrCodeCodec.decodeQrFromBitmap(bmp)
  }

  suspend fun verifyLicensePrecheck(rawLicenseText: String): LicensePayload = withContext(Dispatchers.IO) {
    val identity = cryptoProvider.getOrCreateDeviceIdentity()
    val lic = DrmLicenseVerifier.verifyAndParseLicense(rawLicenseText, ed25519PublicKeyRawB64)
    require(lic.deviceId == identity.deviceId) {
      "Device mismatch: license was issued for ${lic.deviceId}, this device is ${identity.deviceId}."
    }
    require(
      lic.deviceSigningPubSpkiB64 == identity.signingPubSpkiB64 &&
        lic.deviceWrappingPubSpkiB64 == identity.wrappingPubSpkiB64
    ) {
      "Device Android Keystore public keys do not match this signed license."
    }
    require(DrmLicenseVerifier.verifyLiveDeviceChallenge(cryptoProvider, lic.deviceSigningPubSpkiB64)) {
      "Hardware Keystore key possession check failed."
    }
    lic
  }

  suspend fun verifyStoredActivation(): DrmGateState = mutex.withLock {
    withContext(Dispatchers.IO) {
      val identity = cryptoProvider.getOrCreateDeviceIdentity()
      if (!licenseFile.exists() || !sealedCekFile.exists() || !vaultManifestFile.exists()) {
        return@withContext buildLockedState(null).also { _gateState.value = it }
      }

      val result = runCatching {
        val rawLic = licenseFile.readText(Charsets.UTF_8)
        val license = DrmLicenseVerifier.verifyAndParseLicense(rawLic, ed25519PublicKeyRawB64)
        val settings = settingsRepo.settingsFlow.first()

        val bindingOk = license.deviceId == identity.deviceId &&
          license.deviceSigningPubSpkiB64 == identity.signingPubSpkiB64 &&
          license.deviceWrappingPubSpkiB64 == identity.wrappingPubSpkiB64

        val challengeOk = DrmLicenseVerifier.verifyLiveDeviceChallenge(
          cryptoProvider,
          license.deviceSigningPubSpkiB64,
        )

        val rollbackOk = !(settings.licensedCustomerId == license.customerId &&
          license.licenseEpoch < settings.highestActivatedEpoch)

        val sealedBlob = json.decodeFromString(SealedBlob.serializer(), sealedCekFile.readText(Charsets.UTF_8))
        val cek = cryptoProvider.unsealSecretLocally(sealedBlob)
        val cekHash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cek))
        require(cekHash == license.cekSha256B64) { "Sealed CEK integrity check failed" }

        val manifest = json.decodeFromString(
          ContentPackManifest.serializer(),
          vaultManifestFile.readText(Charsets.UTF_8),
        )
        require(manifest.customerId == license.customerId) {
          "Vault manifest customer mismatch"
        }

        val dbResult = initializer.ensureInitialized(
          forceRecheckOnly = false,
          expectedSubjects = license.purchasedSubjects,
        )
        if (dbResult is DatabaseInitResult.AwaitingActivation) {
          error(dbResult.message)
        }
        if (dbResult is DatabaseInitResult.VerificationFailed) {
          error(dbResult.message)
        }

        val report = AntiTamperInspector.evaluate(
          context = context,
          signatureValid = true,
          deviceBindingValid = bindingOk,
          keystoreChallengePassed = challengeOk,
          rollbackCheckPassed = rollbackOk,
        )
        if (!report.allCriticalPassed) {
          error(report.summaryMessage)
        }

        DrmGateState.Activated(
          license = license,
          manifest = manifest,
          identity = identity,
          tamperReport = report,
          activatedAtMs = license.issuedAtEpochMs,
        )
      }

      result.fold(
        onSuccess = { activated ->
          _gateState.value = activated
          activated
        },
        onFailure = { err ->
          val locked = buildLockedState(err.message ?: "Offline license verification failed.")
          _gateState.value = locked
          locked
        },
      )
    }
  }

  suspend fun activateWithBundleUri(bundleUri: Uri): DrmGateState = withContext(Dispatchers.IO) {
    val stageBundle = File(drmDir, "staging_bundle.zip")
    context.contentResolver.openInputStream(bundleUri)?.use { input ->
      stageBundle.outputStream().use { out -> input.copyTo(out) }
    } ?: error("Unable to read selected .entbundle file.")

    var rawLic: String? = null
    val stagedPack = File(drmDir, "staging_pack.entpack")
    try {
      ZipInputStream(stageBundle.inputStream().buffered()).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          when {
            entry.name.endsWith(".entlic") -> {
              rawLic = zis.readBytes().toString(Charsets.UTF_8)
            }
            entry.name.endsWith(".entpack") -> {
              stagedPack.outputStream().use { out -> zis.copyTo(out) }
            }
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
      val licText = rawLic ?: error("Bundle does not contain a valid .entlic license.")
      require(stagedPack.exists() && stagedPack.length() > 0L) {
        "Bundle does not contain content.entpack."
      }
      activateWithLicenseAndPack(licText) { stagedPack.inputStream().buffered() }
    } finally {
      secureDeleteFile(stageBundle)
      secureDeleteFile(stagedPack)
    }
  }

  suspend fun activateWithLicenseAndPackUris(
    licenseRawOrUri: Pair<String?, Uri?>,
    packUri: Uri,
  ): DrmGateState = withContext(Dispatchers.IO) {
    val (rawText, licUri) = licenseRawOrUri
    val licContent = when {
      !rawText.isNullOrBlank() -> rawText.trim()
      licUri != null -> context.contentResolver.openInputStream(licUri)?.bufferedReader()?.use { it.readText() }
        ?: error("Unable to read selected .entlic file.")
      else -> error("Provide a signed .entlic license file or ENTLIC1 token.")
    }
    activateWithLicenseAndPack(licContent) {
      context.contentResolver.openInputStream(packUri)?.buffered()
        ?: error("Unable to open selected .entpack file.")
    }
  }

  suspend fun activateWithLicenseAndPack(
    rawLicenseText: String,
    openPackStream: () -> InputStream,
  ): DrmGateState = mutex.withLock {
    withContext(Dispatchers.IO) {
      val identity = cryptoProvider.getOrCreateDeviceIdentity()
      val license = DrmLicenseVerifier.verifyAndParseLicense(rawLicenseText, ed25519PublicKeyRawB64)

      require(license.deviceId == identity.deviceId) {
        "Device mismatch: license was issued for device ${license.deviceId}, this device is ${identity.deviceId}."
      }
      require(
        license.deviceSigningPubSpkiB64 == identity.signingPubSpkiB64 &&
          license.deviceWrappingPubSpkiB64 == identity.wrappingPubSpkiB64
      ) {
        "Device Android Keystore public keys do not match this signed license."
      }
      require(DrmLicenseVerifier.verifyLiveDeviceChallenge(cryptoProvider, license.deviceSigningPubSpkiB64)) {
        "Hardware Keystore signing challenge failed."
      }

      val settings = settingsRepo.settingsFlow.first()
      if (settings.licensedCustomerId == license.customerId &&
        license.licenseEpoch < settings.highestActivatedEpoch
      ) {
        error("Anti-rollback blocked superseded license epoch ${license.licenseEpoch} (< ${settings.highestActivatedEpoch}).")
      }

      // Unwrap Customer CEK using Android Keystore RSA-OAEP private key
      val wrappedBytes = DrmLicenseVerifier.decodeBase64Flexible(license.cekWrappedB64)
      val cek = cryptoProvider.unwrapCekWithDeviceKey(wrappedBytes)
      val cekHash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cek))
      require(cekHash == license.cekSha256B64) {
        "Unwrapped CEK digest verification failed."
      }

      // Extract & verify all `.enc` blobs inside staging directory BEFORE touching live vault
      val stagingDir = File(drmDir, "staging_pack").apply {
        if (exists()) deleteRecursively()
        mkdirs()
      }

      try {
        var manifestText: String? = null
        val extractedEntries = mutableMapOf<String, File>()

        openPackStream().use { stream ->
          ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
              if (!entry.isDirectory) {
                val safeName = entry.name.replace("..", "").trimStart('/')
                if (safeName == "manifest.json") {
                  manifestText = zis.readBytes().toString(Charsets.UTF_8)
                } else {
                  val outFile = File(stagingDir, safeName)
                  outFile.parentFile?.mkdirs()
                  outFile.outputStream().use { out -> zis.copyTo(out) }
                  extractedEntries[safeName] = outFile
                }
              }
              zis.closeEntry()
              entry = zis.nextEntry
            }
          }
        }

        val mfRaw = manifestText ?: error("Missing manifest.json inside .entpack archive.")
        val manifest = json.decodeFromString(ContentPackManifest.serializer(), mfRaw)
        require(manifest.format == "ENTPACK_V1") { "Unsupported pack format: ${manifest.format}" }
        require(manifest.customerId == license.customerId) {
          "Pack belongs to customer ${manifest.customerId}, but license is for ${license.customerId}."
        }
        require(manifest.packId == license.contentPackId) {
          "Content pack ID mismatch (${manifest.packId} != ${license.contentPackId})."
        }

        var mcqsPlainJson: String? = null
        // Cryptographically verify every single encrypted asset in the pack via AES-256-GCM + AAD + SHA-256
        for (asset in manifest.assets) {
          val encFile = extractedEntries[asset.encFile]
            ?: error("Missing encrypted asset ${asset.encFile} declared in manifest.")
          val plaintext = DrmLicenseVerifier.decryptAndVerifyAsset(
            cek = cek,
            encryptedBlob = encFile.readBytes(),
            customerId = manifest.customerId,
            packId = manifest.packId,
            asset = asset,
          )
          if (asset.assetType == "mcqs") {
            mcqsPlainJson = plaintext.toString(Charsets.UTF_8)
          }
        }

        // Import decrypted MCQs into SQLCipher-encrypted Room database
        if (mcqsPlainJson != null) {
          val dbInit = initializer.importDecryptedMcqsIntoSqlCipher(mcqsPlainJson, license.purchasedSubjects)
          if (dbInit is DatabaseInitResult.VerificationFailed) {
            error(dbInit.message)
          }
        }

        // Persist `.enc` blobs + sealed CEK + signed license atomically into protected app storage
        val assetsFolder = File(drmDir, "assets")
        if (assetsFolder.exists()) assetsFolder.deleteRecursively()
        if (contentDir.exists()) contentDir.deleteRecursively()
        contentDir.mkdirs()
        for (asset in manifest.assets) {
          val src = extractedEntries[asset.encFile]!!
          val dst = File(drmDir, asset.encFile)
          dst.parentFile?.mkdirs()
          src.copyTo(dst, overwrite = true)
        }

        val sealedCek = cryptoProvider.sealSecretLocally(cek)
        sealedCekFile.writeText(json.encodeToString(SealedBlob.serializer(), sealedCek), Charsets.UTF_8)
        vaultManifestFile.writeText(json.encodeToString(ContentPackManifest.serializer(), manifest), Charsets.UTF_8)
        licenseFile.writeText(rawLicenseText.trim(), Charsets.UTF_8)
        settingsRepo.recordActivationEpoch(license.customerId, license.licenseEpoch)

        val report = AntiTamperInspector.evaluate(
          context = context,
          signatureValid = true,
          deviceBindingValid = true,
          keystoreChallengePassed = true,
          rollbackCheckPassed = true,
        )
        val activated = DrmGateState.Activated(
          license = license,
          manifest = manifest,
          identity = identity,
          tamperReport = report,
          activatedAtMs = license.issuedAtEpochMs,
        )
        _gateState.value = activated
        activated
      } finally {
        stagingDir.deleteRecursively()
      }
    }
  }

  /**
   * Imports an updated/replacement Ed25519 `.entlic` for the already-present encrypted `.enc` vault
   * (used when transferring or upgrading license epoch without re-copying the `.entpack`).
   */
  suspend fun applyReplacementLicense(rawLicenseText: String): DrmGateState = mutex.withLock {
    withContext(Dispatchers.IO) {
      val identity = cryptoProvider.getOrCreateDeviceIdentity()
      val license = DrmLicenseVerifier.verifyAndParseLicense(rawLicenseText, ed25519PublicKeyRawB64)
      require(license.deviceId == identity.deviceId) {
        "Replacement license is bound to device ${license.deviceId}, not ${identity.deviceId}."
      }
      require(DrmLicenseVerifier.verifyLiveDeviceChallenge(cryptoProvider, license.deviceSigningPubSpkiB64)) {
        "Hardware Keystore challenge failed."
      }
      val settings = settingsRepo.settingsFlow.first()
      if (settings.licensedCustomerId == license.customerId &&
        license.licenseEpoch < settings.highestActivatedEpoch
      ) {
        error("Cannot downgrade license epoch to ${license.licenseEpoch}.")
      }
      require(vaultManifestFile.exists()) {
        "No existing content pack found on this device. Please import full .entbundle or .entpack."
      }
      val manifest = json.decodeFromString(
        ContentPackManifest.serializer(),
        vaultManifestFile.readText(Charsets.UTF_8),
      )
      require(manifest.customerId == license.customerId && manifest.packId == license.contentPackId) {
        "Replacement license pack ID (${license.contentPackId}) does not match local vault (${manifest.packId})."
      }

      val cek = cryptoProvider.unwrapCekWithDeviceKey(DrmLicenseVerifier.decodeBase64Flexible(license.cekWrappedB64))
      val cekHash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cek))
      require(cekHash == license.cekSha256B64) { "CEK verification failed." }

      val sealed = cryptoProvider.sealSecretLocally(cek)
      sealedCekFile.writeText(json.encodeToString(SealedBlob.serializer(), sealed), Charsets.UTF_8)
      licenseFile.writeText(rawLicenseText.trim(), Charsets.UTF_8)
      settingsRepo.recordActivationEpoch(license.customerId, license.licenseEpoch)

      val report = AntiTamperInspector.evaluate(
        context = context,
        signatureValid = true,
        deviceBindingValid = true,
        keystoreChallengePassed = true,
        rollbackCheckPassed = true,
      )
      val activated = DrmGateState.Activated(
        license = license,
        manifest = manifest,
        identity = identity,
        tamperReport = report,
        activatedAtMs = license.issuedAtEpochMs,
      )
      _gateState.value = activated
      activated
    }
  }

  /**
   * Decrypts a protected study asset (note, past paper, image, or PDF) strictly in memory after
   * re-verifying active license, hardware key possession, subject entitlement, and GCM + SHA-256 integrity.
   */
  suspend fun decryptProtectedAssetBytes(assetId: String): Pair<ContentAssetEntry, ByteArray> =
    withContext(Dispatchers.IO) {
      val state = _gateState.value as? DrmGateState.Activated
        ?: error("Study vault is locked. Activate your license first.")

      require(
        DrmLicenseVerifier.verifyLiveDeviceChallenge(
          cryptoProvider,
          state.license.deviceSigningPubSpkiB64,
        )
      ) { "Device hardware Keystore verification failed." }

      val manifest = state.manifest ?: error("No content manifest loaded.")
      val asset = manifest.assets.firstOrNull { it.assetId == assetId }
        ?: error("Protected asset not found: $assetId")

      val allowedSubjects = state.license.purchasedSubjects.toSet()
      val entitledSubject = "*" in allowedSubjects ||
        asset.subject in allowedSubjects ||
        (asset.subject == "ALL" && allowedSubjects.containsAll(listOf("Ear", "Nose", "Throat")))
      require(entitledSubject) {
        "License does not cover subject '${asset.subject}'."
      }

      val encFile = File(drmDir, asset.encFile)
      require(encFile.exists()) { "Encrypted content blob missing: ${asset.encFile}" }

      val sealedBlob = json.decodeFromString(SealedBlob.serializer(), sealedCekFile.readText(Charsets.UTF_8))
      val cek = cryptoProvider.unsealSecretLocally(sealedBlob)
      val plain = DrmLicenseVerifier.decryptAndVerifyAsset(
        cek = cek,
        encryptedBlob = encFile.readBytes(),
        customerId = state.license.customerId,
        packId = manifest.packId,
        asset = asset,
      )
      asset to plain
    }

  /**
   * Writes a decrypted PDF strictly to app-private `noBackupFilesDir/drm_render/` for `PdfRenderer`,
   * which requires a seekable ParcelFileDescriptor. Caller MUST call `wipeDecryptedTempFile(file)` on exit.
   */
  suspend fun openProtectedPdfDescriptor(assetId: String): Triple<ContentAssetEntry, File, ParcelFileDescriptor> =
    withContext(Dispatchers.IO) {
      val (asset, bytes) = decryptProtectedAssetBytes(assetId)
      val tmpFile = File.createTempFile("render_", ".pdf", renderTmpDir)
      tmpFile.outputStream().use { it.write(bytes) }
      val pfd = ParcelFileDescriptor.open(tmpFile, ParcelFileDescriptor.MODE_READ_ONLY)
      Triple(asset, tmpFile, pfd)
    }

  fun wipeDecryptedTempFile(file: File?) {
    if (file == null) return
    secureDeleteFile(file)
  }

  suspend fun deactivateAndWipeLocalContent(): DrmGateState.Locked = mutex.withLock {
    withContext(Dispatchers.IO) {
      renderTmpDir.listFiles()?.forEach { secureDeleteFile(it) }
      File(drmDir, "assets").takeIf { it.exists() }?.deleteRecursively()
      if (contentDir.exists()) contentDir.deleteRecursively()
      secureDeleteFile(licenseFile)
      secureDeleteFile(sealedCekFile)
      secureDeleteFile(vaultManifestFile)

      database.withTransaction {
        database.backupRestoreDao().clearAttempts()
        database.backupRestoreDao().clearSessions()
        database.backupRestoreDao().clearIncorrect()
        database.backupRestoreDao().clearBookmarks()
        database.backupRestoreDao().clearDailyPractice()
        database.backupRestoreDao().clearAllSubjects()
        database.backupRestoreDao().clearAllMetadata()
      }
      settingsRepo.clearDatasetVerification()

      buildLockedState(null).also { _gateState.value = it }
    }
  }

  private fun secureDeleteFile(file: File) {
    runCatching {
      if (file.exists() && file.isFile) {
        val len = file.length()
        if (len > 0) {
          val zeros = ByteArray(minOf(len.toInt(), 8192))
          file.outputStream().use { out ->
            var remaining = len
            while (remaining > 0) {
              val chunk = minOf(remaining.toInt(), zeros.size)
              out.write(zeros, 0, chunk)
              remaining -= chunk
            }
          }
        }
        file.delete()
      }
    }
  }
}
