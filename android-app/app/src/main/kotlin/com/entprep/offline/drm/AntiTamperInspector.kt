package com.entprep.offline.drm

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import com.entprep.offline.data.local.EntDatabase
import java.security.MessageDigest

object AntiTamperInspector {
  private const val PLAINTEXT_SQLITE_HEADER = "SQLite format 3"

  fun getApkSigningCertificateSha256(context: Context): String {
    return runCatching {
      val pm = context.packageManager
      val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        pkgInfo.signingInfo?.apkContentsSigners?.map { it.toByteArray() } ?: emptyList()
      } else {
        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        @Suppress("DEPRECATION")
        pkgInfo.signatures?.map { it.toByteArray() } ?: emptyList()
      }
      val first = certs.firstOrNull() ?: return@runCatching "UNAVAILABLE"
      MessageDigest.getInstance("SHA-256").digest(first)
        .joinToString("") { "%02x".format(it) }
        .take(24)
        .uppercase()
    }.getOrDefault("UNAVAILABLE")
  }

  /**
   * Verifies that the SQLite database file on disk does NOT begin with plaintext `"SQLite format 3"`.
   * If SQLCipher is active and the DB file has been created, its first 16 bytes are ciphertext.
   */
  fun isDatabaseFileEncryptedOnDisk(context: Context): Boolean {
    val dbFile = context.getDatabasePath(EntDatabase.DATABASE_NAME)
    if (!dbFile.exists() || dbFile.length() < 16) return true
    return runCatching {
      val header = ByteArray(16)
      dbFile.inputStream().use { it.read(header) }
      String(header, Charsets.US_ASCII).startsWith(PLAINTEXT_SQLITE_HEADER).not()
    }.getOrDefault(false)
  }

  fun evaluate(
    context: Context,
    signatureValid: Boolean,
    deviceBindingValid: Boolean,
    keystoreChallengePassed: Boolean,
    rollbackCheckPassed: Boolean,
    verifiedSummaryOverride: String? = null,
  ): TamperCheckReport {
    val sqlCipherOk = isDatabaseFileEncryptedOnDisk(context)
    val debugger = Debug.isDebuggerConnected()
    val certDigest = getApkSigningCertificateSha256(context)
    val summary = when {
      !signatureValid -> "Signature check failed"
      !deviceBindingValid -> "License is bound to a different device"
      !keystoreChallengePassed -> "Hardware Keystore possession challenge failed"
      !rollbackCheckPassed -> "Revoked or older license epoch detected"
      !sqlCipherOk -> "Database header indicates unencrypted SQLite"
      else -> verifiedSummaryOverride ?: "Offline DRM verified (Ed25519 + Keystore + AES-256-GCM + SQLCipher)"
    }
    return TamperCheckReport(
      signatureValid = signatureValid,
      deviceBindingValid = deviceBindingValid,
      keystoreChallengePassed = keystoreChallengePassed,
      rollbackCheckPassed = rollbackCheckPassed,
      sqlCipherFileEncrypted = sqlCipherOk,
      debuggerConnected = debugger,
      apkSigningCertSha256 = certDigest,
      summaryMessage = summary,
    )
  }
}
