# Android Application Architecture

`android-app/` implements **ENT Prep** (`com.entprep.offline`, `v2.0.0`) as a single-module offline-first Android app (`minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, Kotlin `2.3.20`).

---

## Core Architectural Principles

1. **100% Local Encrypted Persistence**
   - Room SQLite (`ent_mcq_bank.db`) is encrypted with **SQLCipher (`net.zetetic:sqlcipher-android:4.21.0`)** via `SupportOpenHelperFactory`, keyed by a 32-byte random passphrase sealed with `AndroidKeyStore` AES-256-GCM.
   - Zero network permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` stripped in `AndroidManifest.xml`), zero HTTP clients, and zero cloud accounts/analytics.
   - Zero plaintext bundled MCQs or private keys ship in APK `assets/`.

2. **Offline DRM, Device Binding & Encrypted Vault (`drm/`)**
   - `AndroidKeystoreCryptoProvider` binds hardware-backed `ECDSA P-256`, `RSA-2048 OAEP`, and `AES-256-GCM` keys to the device.
   - `DrmManager` + `DrmLicenseVerifier` validate Ed25519-signed `.entlic` licenses (`DrmPublicKeyConfig`), prove Keystore key ownership via live ECDSA challenge-response, unwrap customer-unique Content Encryption Keys (`CEK`), and decrypt AES-256-GCM study materials (`MCQs`, `PDFs`, `Clinical Notes`, `Past Papers`, `Images`) on demand.
   - Protected viewers and quiz/review screens enforce `WindowManager.LayoutParams.FLAG_SECURE` via `SecureScreenEffect`.

3. **Quiz & Timed Examination Engine**
   - `EntRepository.startQuizSession(config)` queries matching question IDs in encrypted SQLCipher, honors `shuffleAnswers = false` on 67 order-dependent items, runs Practice and deferred Timed Exams (countdown timer + Navigator grid + auto-submit), tracks streaks & incorrect bank, and supports local SAF JSON backups and custom bank imports.

---

## Package Layout

```text
com.entprep.offline/
├── EntPrepApplication.kt          # Lazy singleton SQLCipher DB, DataStore & DrmManager
├── MainActivity.kt                # DRM Activation Gate -> SQLCipher init -> Navigation
├── NavigationKeys.kt              # Serializable Navigation 3 NavKey destinations
├── Navigation.kt                  # 5-tab NavigationBar + Protected Vault routes
├── drm/
│   ├── DrmPublicKeyConfig.kt      # Pinned Ed25519 PUBLIC verification key ONLY
│   ├── DrmModels.kt               # Activation Request, Signed License & Vault models
│   ├── DeviceCryptoProvider.kt    # AndroidKeyStore ECDSA / RSA-OAEP / AES-GCM provider
│   ├── DrmLicenseVerifier.kt      # BouncyCastle Ed25519 verifier & AES-GCM decryptor
│   ├── QrCodeCodec.kt             # ZXing QR encoder/decoder + zlib transport framing
│   ├── AntiTamperInspector.kt     # Binding, rollback, SQLCipher header & cert checks
│   └── DrmManager.kt              # Offline bundle/license activation & asset decryption
├── data/
│   ├── local/                     # SQLCipher EntDatabase, DatabaseInitializer, Entities, DAOs
│   ├── backup/BackupManager.kt    # Local SAF JSON export & merge restore
│   ├── importer/JsonBankImporter.kt # Local file-picker JSON bank importer
│   └── repository/EntRepository.kt
└── ui/
    ├── theme/                     # Material 3 light/dark + semantic clinical colors
    ├── components/                # Shared MCQ cards, clinical rationale card, FLAG_SECURE
    └── screens/
        ├── drm/                   # ActivationScreen (QR display, JSON/WhatsApp share, import)
        ├── vault/                 # StudyVaultHubScreen & Protected PDF/Note/Paper/Image viewers
        ├── home/, browse/, quiz/, review/, analytics/, settings/
```
