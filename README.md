# ENT Prep — 100% Offline ENT MCQ Bank, Android App & Verified Moodle Pool

A completely local, offline-first Otolaryngology (ENT) MCQ study repository combining:

<div align="center">

<a href="https://github.com/x-dave/ent-prep-offline/releases/latest/download/ent-prep-offline-v1.0.0.apk">
  <img src="docs/assets/download-apk.svg" alt="Download Android APK v1.0.0 (20.9 MB, 100% Offline)" width="460" />
</a>

**[Direct Download: `ent-prep-offline-v1.0.0.apk`](https://github.com/x-dave/ent-prep-offline/releases/latest/download/ent-prep-offline-v1.0.0.apk)** • **[All Releases](https://github.com/x-dave/ent-prep-offline/releases)**

`Android 8.0+ (minSdk 26)` • `20.9 MB (21,915,216 bytes)` • `Zero Network Permissions` • `SHA-256: da9a89299756acc37c44e0e2b4ffe10d2147353eacedb0201946e4a2b4128575`

</div>

1. **Original Source PDF Pools (`pdfs/`)** — Raw ENT MCQ pools (`EAR_pool.pdf`, `NOSE_pool.pdf`, `THROAT_pool.pdf`).
2. **Medically Verified Dataset & Moodle XML (`dataset/`)** — All **1,434** deduplicated, normalized, and medically audited MCQs (`Ear: 437`, `Nose: 382`, `Throat: 615`), including **114** verified answer-key corrections, clinical explanations, and a ready-to-import Moodle XML bank.
3. **100% Local Offline Android Application (`android-app/`)** — Built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room SQLite (`EntDatabase`), and Preferences DataStore. Zero network permissions, zero cloud backends, and zero accounts or telemetry.
4. **Reproducible Python Processing Pipeline (`scripts/`)** — PDF stream extraction, cleaning, Moodle XML generation/validation, chapter classification, and Room SQLite pre-population.

---

## Verified Question Bank Summary

| Subject | PDF Pages | Verified MCQs | Key Corrections | Bundled Asset Table |
| --- | ---: | ---: | ---: | --- |
| **Ear** | 71 | **437** | 21 | `questions` (`subject_name = 'Ear'`) |
| **Nose** | 61 | **382** | 31 | `questions` (`subject_name = 'Nose'`) |
| **Throat** | 94 | **615** | 62 | `questions` (`subject_name = 'Throat'`) |
| **Total** | **226** | **1,434** | **114** | **6,895 total options** |

Additional dataset refinements documented in [`dataset/corrections_report.md`](dataset/corrections_report.md) and [`docs/DATA_PREPARATION.md`](docs/DATA_PREPARATION.md):
- **2** cross-file boundary duplicates removed (`Ear` p.71 / `Nose` p.1 overlap; `Nose` p.61 / `Throat` p.1 overlap)
- **3** truncated source MCQs restored (`NOSE-376`, `THROAT-361`, `THROAT-363`)
- **22** stem typo fixes & **12** option typo fixes
- **1** verified multi-select MCQ (`THROAT-197`, 3 correct answers out of 7 options)
- **67** order-dependent MCQs protected with `shuffle_answers = false` (e.g., *"All of the above"*, *"Both a & b"*)
- Categorized into **17 clinical ENT chapters** (7 Ear, 6 Nose, 4 Throat)

---

## 100% Offline & Local Privacy Architecture

- **Zero Network Permissions**: [`android-app/app/src/main/AndroidManifest.xml`](android-app/app/src/main/AndroidManifest.xml) explicitly strips `android.permission.INTERNET`, `android.permission.ACCESS_NETWORK_STATE`, and `android.permission.ACCESS_WIFI_STATE` with `tools:node="remove"`.
- **No Remote Dependencies**: No Firebase, Supabase, REST APIs, analytics SDKs, cloud backups, or authentication.
- **Pre-Populated Room SQLite Bundle**: Ships with [`ent_mcq_bank.db`](android-app/app/src/main/assets/databases/ent_mcq_bank.db) (`2.59 MB`) and fallback asset [`ent_mcqs_verified.json`](android-app/app/src/main/assets/ent_mcqs_verified.json) (`2.11 MB`).
- **One-Time First-Install Verification**: [`DatabaseInitializer`](android-app/app/src/main/kotlin/com/entprep/offline/data/local/DatabaseInitializer.kt) confirms `Ear = 437`, `Nose = 382`, `Throat = 615`, `Total = 1,434` on initial install and persists completion state so subsequent launches never overwrite user study progress.

---

## Android App Features (`android-app/`)

- **Dashboard (`Home`)**: Study progress coverage, subject breakdown cards, active daily streak banner, quick-launch actions, and in-progress quiz resume cards.
- **Browse & Study (`Browse` + `Question Detail`)**: Offline SQLite full-text search across stems, options, explanations, chapters, IDs, and original PDF numbers; filters by Subject, Chapter, Exam Tag (`IMDC`, `HBS`, `UHS`, etc.), `Bookmarked`, `Incorrect`, `Key Corrected`, and `Unattempted`; single- and multi-select self-check; original-PDF-vs-verified key comparison badges; personal study notes.
- **Unlimited Practice Quizzes & Timed Examinations (`Quizzes`)**: Configurable presets and custom builders by subject, chapter, pool filter, question count, randomization, and exam time limit. Timed Exams track countdown timers (`MM:SS`), support flagging and a Question Navigator grid, defer grading until submission (including automatic submission at `00:00`), and produce subject-level score sheets with full rationales.
- **Bookmarks & Incorrect Questions Bank**: Dedicated review lists with personal notes, wrong-attempt counters, mastery resolution (`Mark Mastered`), and 1-tap targeted drills.
- **Performance Analytics (`Analytics`)**: Overall accuracy, coverage metrics, 14-day local `Canvas` study volume chart, chapter focus areas sorted lowest-accuracy first, streak history, and clickable quiz/exam session logs.
- **Local Backup, Restore & JSON Expansion (`Settings`)**: Export/restore full study progress, notes, streaks, sessions, and custom banks via Android's Storage Access Framework (SAF), plus local JSON question-bank import adding new subjects/MCQs directly into Room SQLite, and live SQLite storage diagnostics.

---

## Repository Structure

```text
ent-prep-offline/
├── README.md
├── docs/
│   ├── ARCHITECTURE.md            # App architecture, layers, offline guarantees
│   ├── DATA_PREPARATION.md        # PDF extraction, key auditing, chapter taxonomy
│   ├── DATABASE_SCHEMA.md         # 9 Room SQLite entities, FKs, indexes & identity hash
│   ├── JSON_IMPORT_FORMAT.md      # Local JSON expansion bank & backup schemas
│   └── OFFLINE_VERIFICATION.md    # APK manifest audit & Robolectric test verification
├── pdfs/
│   ├── EAR_pool.pdf               # Original Ear MCQ pool (71 pages)
│   ├── NOSE_pool.pdf              # Original Nose MCQ pool (61 pages)
│   └── THROAT_pool.pdf            # Original Throat MCQ pool (94 pages)
├── dataset/
│   ├── ent_mcqs_verified.json     # 1,434 verified MCQs with explanations & tags
│   ├── ent_mcqs_moodle_pool.xml   # Moodle XML pool ready for LMS import
│   └── corrections_report.md      # Detailed table of all 114 corrected answer keys
├── scripts/
│   ├── extract_pdfs.py            # Raw PDF stream/font/RGB color extractor
│   ├── parse_mcqs.py              # Visual line grouping & option/key/note parser
│   ├── clean_parsed.py            # Noise stripping & deduplication across pools
│   ├── audit_raw.py               # Encoding & option-prefix QA checks
│   ├── make_batches.py            # Verification batch generator
│   ├── audit_verified.py          # Verified key/index integrity checks
│   ├── build_moodle_xml.py        # Moodle XML generator
│   ├── validate_moodle_xml.py     # Strict XML 1.0 & fraction validator
│   ├── classify_chapters.py       # 17-chapter clinical taxonomy classifier
│   └── build_prepopulated_db.py   # Room 1.json DDL SQLite asset builder
└── android-app/                   # Complete Android Studio / Gradle project
    ├── app/src/main/kotlin/com/entprep/offline/
    ├── app/src/main/assets/databases/ent_mcq_bank.db
    ├── app/src/main/assets/ent_mcqs_verified.json
    ├── app/schemas/com.entprep.offline.data.local.EntDatabase/1.json
    └── app/src/test/kotlin/com/entprep/offline/OfflineDatabaseVerificationTest.kt
```

---

## Quick Start

### 1. Build & Test the Offline Android App
Requirements: **JDK 17** and **Android SDK** (`compileSdk 36`, `targetSdk 36`, `minSdk 26`).

```bash
cd android-app

# Run offline Robolectric & Room SQLite verification tests
./gradlew :app:testDebugUnitTest

# Build debug APK (app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug
```

Windows PowerShell:
```powershell
cd android-app
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

### 2. Import into Moodle
1. Open your Moodle course **Question bank -> Import**.
2. Choose **Moodle XML format**.
3. Upload [`dataset/ent_mcqs_moodle_pool.xml`](dataset/ent_mcqs_moodle_pool.xml) to import categories `$course$/top/ENT MCQs/Ear` (437), `$course$/top/ENT MCQs/Nose` (382), and `$course$/top/ENT MCQs/Throat` (615).

### 3. Extend the Android Bank with Local JSON Files
Open **Settings -> Import Local JSON Question Bank -> Choose JSON File to Import** inside the app and pick any JSON matching [`docs/JSON_IMPORT_FORMAT.md`](docs/JSON_IMPORT_FORMAT.md).

---

## Documentation Index

- [`docs/DATA_PREPARATION.md`](docs/DATA_PREPARATION.md) — How the source PDFs were extracted, cleaned, medically verified, and classified
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Android Jetpack Compose, Navigation 3, Room & DataStore architecture
- [`docs/DATABASE_SCHEMA.md`](docs/DATABASE_SCHEMA.md) — SQLite tables, foreign keys, indices, and Room schema hash
- [`docs/JSON_IMPORT_FORMAT.md`](docs/JSON_IMPORT_FORMAT.md) — Adding local JSON banks and local JSON backup/restore format
- [`docs/OFFLINE_VERIFICATION.md`](docs/OFFLINE_VERIFICATION.md) — Offline APK permission checks and Robolectric test coverage
- [`dataset/corrections_report.md`](dataset/corrections_report.md) — Question-by-question report of all 114 key corrections
