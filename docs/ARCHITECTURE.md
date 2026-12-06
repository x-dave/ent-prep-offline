# Android Application Architecture

`android-app/` implements **ENT Prep** (`com.entprep.offline`) as a single-module offline-first Android app (`minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, Kotlin `2.3.20`).

---

## Core Architectural Principles

1. **100% Local Persistence**
   - All bundled MCQs, clinical explanations, options, answer keys, bookmarks, personal notes, incorrect tracking, quiz sessions, timed-exam attempts, daily practice streaks, and custom imported question banks live in a local Room SQLite database (`ent_mcq_bank.db`).
   - App preferences and first-install verification flags are stored locally in Preferences DataStore (`ent_prep_settings`).
   - Zero network permissions (`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` removed in `AndroidManifest.xml`), zero HTTP/gRPC libraries, zero cloud accounts or analytics.

2. **First-Install Initialization & Verification**
   - `EntDatabase` opens `createFromAsset("databases/ent_mcq_bank.db")` with foreign keys enabled (`PRAGMA foreign_keys = ON;`).
   - On launch, `MainActivity` triggers `EntRepository.initializeDatabase()` -> `DatabaseInitializer.ensureInitialized()`.
   - On first install:
     1. Checks whether bundled rows already exist; if missing (e.g., fallback test scenario), imports `assets/ent_mcqs_verified.json` transactionally.
     2. Verifies exact bundled subject counts: `Ear = 437`, `Nose = 382`, `Throat = 615`, `Total = 1,434`.
     3. Writes `initial_import_completed = true` to `database_metadata` and marks `FIRST_INSTALL_VERIFIED = true` in DataStore.
   - On all subsequent launches, checks metadata/DataStore flags and skips asset re-import so user bookmarks, streaks, history, and imported banks remain intact.

3. **Quiz & Timed Examination Engine**
   - `EntRepository.startQuizSession(config)` queries matching question IDs in SQLite, optionally randomizes question order, and builds per-attempt `displayed_order_json` respecting `shuffleOptions && question.shuffleAnswers` (preventing option scrambling on the 67 order-dependent questions).
   - **Practice Modes (`PRACTICE`, `INCORRECT_REVIEW`, `BOOKMARK_REVIEW`)**: Record and grade attempts immediately (or on explicit "Check Answer" for multi-select / deferred setting), updating `incorrect_questions` and `daily_practice_activity` transactionally.
   - **Timed Exam Mode (`TIMED_EXAM`)**: Persists selected indices with `is_correct = null` during the exam, tracks elapsed seconds in Room every 5 seconds, auto-submits when `elapsedSeconds >= timeLimitSeconds`, grades all attempts upon submission, and navigates to `SessionReviewScreen`.

---

## Package Layout

```text
com.entprep.offline/
├── EntPrepApplication.kt          # Lazy singleton database, DataStore, and repository
├── MainActivity.kt                # Edge-to-edge host, DB init gate & theme binding
├── NavigationKeys.kt              # Serializable Navigation 3 NavKey destinations
├── Navigation.kt                  # 5-tab NavigationBar shell + NavDisplay routing
├── data/
│   ├── local/
│   │   ├── EntDatabase.kt         # Room database definition & asset copy config
│   │   ├── DatabaseInitializer.kt # First-install verifier + JSON fallback loader
│   │   ├── SettingsDataStore.kt   # Preferences DataStore (theme, quiz defaults, init flags)
│   │   ├── entity/Entities.kt     # 9 Room @Entity classes
│   │   ├── dao/Daos.kt            # 7 Room @Dao interfaces
│   │   └── model/                 # Room projection/relation models & JSON DTOs
│   ├── backup/BackupManager.kt    # Full local SAF JSON export & merge restore
│   ├── importer/JsonBankImporter.kt # Local file-picker JSON bank importer
│   └── repository/EntRepository.kt  # Unified reactive study/quiz/analytics API
└── ui/
    ├── theme/                     # Material 3 light/dark + semantic clinical colors
    ├── components/                # Shared MCQ cards, clinical rationale card, stat tiles
    └── screens/
        ├── home/                  # Dashboard & subject overview
        ├── browse/                # Search/filter browser + interactive detail study screen
        ├── quiz/                  # QuizHub, QuizSetup, ActiveQuiz, SessionReview
        ├── review/                # BookmarksScreen & IncorrectBankScreen
        ├── analytics/             # Analytics charts, chapter mastery & session history
        └── settings/              # Preferences, SAF backup/restore, JSON import & diagnostics
```
