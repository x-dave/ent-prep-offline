# ENT Prep — Offline ENT MCQ Bank, DRM Licensing & Verified Moodle Pool

An offline-first Otolaryngology (ENT) study ecosystem built around **1,434 medically verified MCQs** (`114` answer-key corrections), **SQLCipher encrypted storage**, **one-time purchase Ed25519 offline DRM**, a **Python Desktop Admin Dashboard**, and a **Moodle XML bank**:

<div align="center">

<a href="https://github.com/x-dave/ent-prep-offline/releases/latest/download/ent-prep-offline-v2.0.0.apk">
  <img src="docs/assets/download-apk.svg" alt="Download Android APK v2.0.0 (30.3 MB, Offline DRM)" width="460" />
</a>

**[Direct Download: `ent-prep-offline-v2.0.0.apk`](https://github.com/x-dave/ent-prep-offline/releases/latest/download/ent-prep-offline-v2.0.0.apk)** • **[All Releases](https://github.com/x-dave/ent-prep-offline/releases)**

`v2.0.0` • `Android 8.0+ (minSdk 26)` • `30.3 MB (31,808,085 bytes)` • `Zero Network Permissions` • `SHA-256: 279fd88a10d906a55ecbf630f6b9c63f0fdc58d76ac33111ccfe4a11051d866d`

</div>

---

## Key Components

1. **Android Application (`android-app/`)** — Native Kotlin + Jetpack Compose + Material 3 + Navigation 3 + Room SQLite encrypted with **SQLCipher**, device-bound **Android Keystore** keys, **Ed25519** signature verification, **AES-256-GCM** Study Vault (`PDFs`, `Notes`, `Past Papers`, `Diagrams`), QR code request/license exchange (`ZXing`), WhatsApp/FileProvider sharing, and `FLAG_SECURE` screen protection.
2. **Python Admin Dashboard (`admin-tool/`)** — Local Tkinter console (`Open-Admin-Dashboard.bat` / `admin_dashboard.py`) + CLI (`admin_cli.py`) to manage customers, record one-time lifetime purchases, review **Activation Requests**, manually verify payments, approve/reject requests, bind or replace devices, encrypt unique per-customer `.entpack` / `.entbundle` archives, and export signed `.entlic` files and License QR PNGs using an admin-only Ed25519 private key.
3. **Protected Study Materials Corpus (`study-materials/` & `pdfs/`)** — Original source PDFs (`EAR_pool.pdf`, `NOSE_pool.pdf`, `THROAT_pool.pdf`), clinical revision notes, exam-tagged past papers, and ENT reference PNG diagrams packaged & AES-256-GCM encrypted per customer by `admin-tool`.
4. **Verified Dataset & Moodle XML (`dataset/`)** — All **1,434** deduplicated, audited MCQs (`Ear: 437`, `Nose: 382`, `Throat: 615`), including **114** corrected answer keys and clinical rationales.
5. **Reproducible Processing Scripts (`scripts/`)** — PDF extraction, cleaning, Moodle XML generation/validation, chapter classification, and DB build utilities.

---

## Verified Question Bank Summary

| Subject | PDF Pages | Verified MCQs | Key Corrections | Encrypted Asset Key |
| --- | ---: | ---: | ---: | --- |
| **Ear** | 71 | **437** | 21 | Encrypted in `mcqs_verified.enc` & `pdf_ear_pool.enc` |
| **Nose** | 61 | **382** | 31 | Encrypted in `mcqs_verified.enc` & `pdf_nose_pool.enc` |
| **Throat** | 94 | **615** | 62 | Encrypted in `mcqs_verified.enc` & `pdf_throat_pool.enc` |
| **Total** | **226** | **1,434** | **114** | **6,895 total options** |

---

## Offline DRM & Zero-Network Guarantees

- **Zero Network Permissions**: [`android-app/app/src/main/AndroidManifest.xml`](android-app/app/src/main/AndroidManifest.xml) removes `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_WIFI_STATE` (`tools:node="remove"`).
- **One-Time Purchase / Lifetime Access**: `ONE_TIME_LIFETIME` licenses with no subscriptions or recurring billing.
- **Zero Plaintext MCQs or Private Keys in APK**: Only the 32-byte **Ed25519 Public Verification Key** (`DrmPublicKeyConfig.kt`) ships inside the APK; `assets/` carries no plaintext MCQs or private signing keys.
- **Device-Bound Keystore Protection**: Each device generates non-exportable `ECDSA P-256`, `RSA-2048 OAEP`, and `AES-256-GCM` keys in `AndroidKeyStore`. Both the SQLCipher DB passphrase and the customer's unwrapped Content Encryption Key (`CEK`) are sealed inside hardware-backed Keystore storage.
- **Anti-Tampering & `FLAG_SECURE`**: Enforces Ed25519 verification, live Keystore challenge-response, monotonic `license_epoch` rollback prevention, AES-256-GCM + SHA-256 asset verification, on-disk SQLCipher header checks, and `FLAG_SECURE` across protected viewers & quiz screens.

---

## Repository Structure

```text
ent-prep-offline/
├── README.md
├── docs/
│   ├── DRM_AND_LICENSING.md       # Offline DRM, Keystore, Ed25519 & manual activation flow
│   ├── ARCHITECTURE.md            # Android Jetpack Compose, SQLCipher & DRM architecture
│   ├── DATA_PREPARATION.md        # PDF extraction, key auditing & 17-chapter taxonomy
│   ├── DATABASE_SCHEMA.md         # 9 Room SQLCipher tables, FKs & identity hash
│   ├── JSON_IMPORT_FORMAT.md      # Custom local JSON expansion & backup schemas
│   └── OFFLINE_VERIFICATION.md    # APK permission audit & Python/Android verification results
├── admin-tool/                    # Local Admin Dashboard & Packaging Suite
│   ├── Open-Admin-Dashboard.bat   # Windows 1-click launcher
│   ├── admin_dashboard.py         # Tkinter Desktop UI (Requests Inbox, Purchases, Transfers, Keys)
│   ├── admin_cli.py               # Scriptable Admin CLI
│   ├── admin_db.py                # Local SQLite admin_vault.db manager
│   ├── drm_crypto.py              # Ed25519 signing, ECDSA verification, RSA-OAEP & AES-GCM
│   ├── prepare_study_materials.py # Clinical notes, past papers & diagram generator
│   └── test_admin_drm.py          # Admin & encryption pipeline unit tests
├── study-materials/               # Source clinical notes, past papers & anatomical diagrams
├── pdfs/                          # EAR_pool.pdf, NOSE_pool.pdf, THROAT_pool.pdf
├── dataset/                       # Verified JSON, Moodle XML & 114-item corrections report
├── scripts/                       # PDF parsing, Moodle XML & validation Python scripts
└── android-app/                   # Android Studio / Gradle project (SQLCipher + Offline DRM)
```

---

## Quick Start

### 1. Open the Python Admin Dashboard (Admin PC)
Requires Python 3.10+ (`pip install cryptography pillow qrcode`):

- **Windows Double-Click**: Open [`admin-tool/Open-Admin-Dashboard.bat`](admin-tool/Open-Admin-Dashboard.bat)
- **Or Terminal**:
```bash
cd admin-tool
python admin_dashboard.py
```

### 2. Student Offline Activation Workflow (No Internet Needed)
1. Install [`ent-prep-offline-v2.0.0.apk`](https://github.com/x-dave/ent-prep-offline/releases/latest/download/ent-prep-offline-v2.0.0.apk) on Android 8.0+.
2. App generates a unique Keystore-signed **Activation Request** (`request_id`, `product_id`, `app_version`, `content_package_id`, `device_id`, public keys) displayed as a QR code (`ENTREQZ1:...`), exportable as `.json`, or shareable via WhatsApp.
3. Admin imports the request in **Tab 1 (`Activation Requests Inbox`)**, verifies payment manually, clicks **Approve & Generate Signed License**, and sends back the `.entbundle` (or `.entlic` / License QR PNG + `.entpack`).
4. Student imports the file or License QR image inside **ENT Prep** -> Ed25519 signature, device binding, and AES-256-GCM integrity verify offline, unlocking the encrypted SQLCipher bank and Study Vault.

### 3. Build & Test Android Project
```bash
cd android-app
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

### 4. Import into Moodle
Upload [`dataset/ent_mcqs_moodle_pool.xml`](dataset/ent_mcqs_moodle_pool.xml) via **Question bank -> Import -> Moodle XML format** (`$course$/top/ENT MCQs/{Ear,Nose,Throat}`).

---

## Documentation Index
- [`docs/DRM_AND_LICENSING.md`](docs/DRM_AND_LICENSING.md)
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- [`docs/DATA_PREPARATION.md`](docs/DATA_PREPARATION.md)
- [`docs/DATABASE_SCHEMA.md`](docs/DATABASE_SCHEMA.md)
- [`docs/JSON_IMPORT_FORMAT.md`](docs/JSON_IMPORT_FORMAT.md)
- [`docs/OFFLINE_VERIFICATION.md`](docs/OFFLINE_VERIFICATION.md)
- [`dataset/corrections_report.md`](dataset/corrections_report.md)
