# Offline Verification & Testing Guide

This document describes the automated and CLI verification performed on **ENT Prep** (`com.entprep.offline`).

---

## 1. APK Manifest Permission Audit

Inspecting the built debug APK (`app-debug.apk`) with Android SDK `apkanalyzer`:

```bash
apkanalyzer manifest print app/build/outputs/apk/debug/app-debug.apk
```

Observed permissions in merged APK manifest:
- Only `com.entprep.offline.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
- **Zero** `android.permission.INTERNET`
- **Zero** `android.permission.ACCESS_NETWORK_STATE`
- **Zero** `android.permission.ACCESS_WIFI_STATE`

Bundled assets verified inside the built APK:
- `assets/databases/ent_mcq_bank.db` (`2,592,768` bytes)
- `assets/ent_mcqs_verified.json` (`2,112,784` bytes)

---

## 2. Automated Offline Verification Suite

Implemented in [`OfflineDatabaseVerificationTest.kt`](../android-app/app/src/test/kotlin/com/entprep/offline/OfflineDatabaseVerificationTest.kt) (Robolectric + Room SQLite):

| Test Case | Verified Behavior |
| --- | --- |
| `manifestContainsZeroNetworkPermissions` | Asserts `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_WIFI_STATE` are absent from `PackageManager.GET_PERMISSIONS`. |
| `firstInstallInitializesAndVerifiesExact1434CountsOnce` | Copies `assets/databases/ent_mcq_bank.db`, verifies `Ear = 437`, `Nose = 382`, `Throat = 615`, `Total = 1,434`, and `6,895` option rows; verifies second launch sets `wasFirstInstallRun = false` and preserves bookmarks/notes. |
| `browseSearchFiltersAndKeyCorrectionMetadataWorkOffline` | Queries all `1,434` questions, `114` key-corrected items, full-text search (`"cholesteatoma"` in `Ear`), and multi-select metadata (`THROAT-197`, `correct_indices = [4, 5, 6]`). |
| `practiceTimedExamWrongBankAnalyticsAndStreaksPersistLocally` | Runs Practice quiz grading, verifies wrong-bank persistence, executes a Timed Exam confirming `isCorrect == null` before submission, grades on submission, and checks `OverallStatsRow` and `StreakSummary`. |
| `localBackupRestoreAndJsonBankImportPersistInRoom` | Imports a local JSON bank adding a new subject (`Pediatric ENT`) and 2 custom MCQs (`totalAllCount = 1,436`, duplicate `EAR-001` skipped), exports backup JSON, clears user state, and restores everything cleanly. |
| `jsonAssetFallbackInitializesEmptyRoomDatabase` | Starts from an empty in-memory Room DB and verifies `DatabaseInitializer` falls back to `assets/ent_mcqs_verified.json` and confirms `437 / 382 / 615 / 1,434`. |

---

## 3. Reproducing Build & Tests Completely Offline

After Gradle caches dependencies once:

```bash
cd android-app
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon --no-configuration-cache --offline --rerun-tasks
```

Last verified run:
- `6 tests, 0 skipped, 0 failures, 0 errors` (`TEST-com.entprep.offline.OfflineDatabaseVerificationTest.xml`)
- Full APK build (`assembleDebug`): `BUILD SUCCESSFUL`
