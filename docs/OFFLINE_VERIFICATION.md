# Offline Verification & Testing Guide

This document summarizes all automated and CLI verification checks on **ENT Prep** (`com.entprep.offline` `v2.0.0`).

---

## 1. APK Manifest, Asset & Native Library Audit

Inspecting the built debug APK (`app-debug.apk`, `38,106,643` bytes, SHA-256 `3ab6f108b040412fe8d051769337bbb1a4adf4746b75da99e2073d57efa5ce2a`):

```bash
apkanalyzer manifest permissions app/build/outputs/apk/debug/app-debug.apk
```

Observed results:
- **Zero** `android.permission.INTERNET`, `ACCESS_NETWORK_STATE`, or `ACCESS_WIFI_STATE` permissions (only `com.entprep.offline.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`).
- **Zero** plaintext MCQ JSON/SQLite files under `assets/`.
- **Zero** private keys (`*.pem` / `*.key`) anywhere inside `android-app/`.
- **Native SQLCipher binaries** (`libsqlcipher.so`) packaged for `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.

---

## 2. Python Admin Tool Verification (`admin-tool/test_admin_drm.py`)

`python test_admin_drm.py` (`4/4` tests passed):
- `test_full_purchase_activation_encryption_and_device_replacement`: verifies unique customer CEKs, payment verification gating, Ed25519 signing/tamper rejection, RSA-OAEP wrapping, AES-256-GCM decryption & SHA-256 verification across all 5 content types (`mcqs`, `pdfs`, `notes`, `past_papers`, `images`), and Device 1 -> Device 2 replacement with CEK rotation.
- `test_activation_requests_inbox_approve_reject_and_qr_export`: verifies request import, payment gating, approval + `.entlic` / License QR PNG / `.entbundle` generation, and request rejection workflow.
- `test_6digit_pin_generation_checksum_payment_gate_and_bundled_vault`: verifies Short Device Code typo checksum validation, payment receipt gating, PBKDF2 6-digit code generation, and AES-256-GCM decryption of `bundled_vault.bin`.
- `test_web_admin_portal_endpoints`: verifies the local Browser Admin Portal (`admin_web.py`) HTTP endpoints and 6-digit code issuance.

---

## 3. Android Offline Verification Suites (`:app:testDebugUnitTest`)

### [`DrmOfflineSecurityTest.kt`](../android-app/app/src/test/kotlin/com/entprep/offline/DrmOfflineSecurityTest.kt) (`4/4` passed)
- `crossPlatformSixDigitOfflinePinActivationLockoutAndVaultDecryption`: cross-platform Python↔Android 6-digit PBKDF2 PIN parity, `Ear`-only `437`-MCQ restriction, `1,434`-MCQ full unlock, persistent Keystore cold-restart check, and brute-force cooldown after `5` failed guesses.
- `manualQrAndJsonRequestApprovalRejectAndAirplaneModeActivation`: student Keystore request -> ZXing QR round-trip -> Python Admin Inbox import (JSON + QR) -> payment verification -> Approve & Reject -> Android decodes Admin License QR PNG -> verifies Ed25519 signature -> unlocks `1,434` MCQs offline.
- `crossPlatformOfflineActivationDecryptionTamperAndDeviceTransfer`: end-to-end activation, AES-256-GCM decryption of PDF/PNG/Note/Past Paper, tamper rejection, partial entitlement isolation (`Ear`-only blocks `Nose` PDF), and Device 1 -> Device 2 transfer + rollback blocking.
- `noPrivateKeyPresentInAndroidAppSourceOrAssets`: verifies zero private keys in `android-app/`.

### [`OfflineDatabaseVerificationTest.kt`](../android-app/app/src/test/kotlin/com/entprep/offline/OfflineDatabaseVerificationTest.kt) (`6/6` passed)
- `manifestContainsZeroNetworkPermissionsAndNoPlaintextBundledAssets`
- `firstInstallInitializesAndVerifiesExact1434CountsOnce`
- `browseSearchFiltersAndKeyCorrectionMetadataWorkOffline`
- `practiceTimedExamWrongBankAnalyticsAndStreaksPersistLocally`
- `localBackupRestoreAndJsonBankImportPersistInRoom`
- `unactivatedDatabaseRemainsLockedUntilLicensed`

> **Test Environment Note**: Robolectric JVM unit tests execute with `EntDatabase.buildForTesting(...)` and `JvmKeystoreTestDouble` because native ARM/x86 Android `libsqlcipher.so` and hardware `AndroidKeyStore` cannot run on a Windows JVM. Install `ent-prep-offline-v2.0.0.apk` on Android 8.0+ in Airplane Mode for hardware testing.
