# Local Room + SQLCipher Schema (`EntDatabase` v1)

- **Database file**: `ent_mcq_bank.db` encrypted at rest with **SQLCipher (`net.zetetic:sqlcipher-android:4.21.0`)** using an Android Keystore AES-256-GCM sealed 32-byte key (`filesDir/drm/sealed_db_key.json`)
- **Room Schema JSON**: `android-app/app/schemas/com.entprep.offline.data.local.EntDatabase/1.json`
- **Room Identity Hash**: `f3a7c6928e816544441aaf3c05726bf9`
- **Foreign Keys**: Enforced (`PRAGMA foreign_keys = ON;`)

---

## Tables Overview (9 Entities)

| Table | Primary Key | Purpose |
| --- | --- | --- |
| `subjects` | `name` | Bundled (`Ear`, `Nose`, `Throat`) and locally imported subjects with sort order |
| `questions` | `id` | All 1,434 bundled + custom MCQs, stems, serialized options/indices, explanations, chapters, tags |
| `question_options` | `id` (auto) | Normalized per-option rows (`6,895` bundled rows) FK-linked to `questions.id` |
| `bookmarks` | `question_id` | Bookmarked questions, personal study notes, and bookmark timestamps |
| `incorrect_questions` | `question_id` | Wrong-answer tracker (`wrong_count`, `correct_after_wrong_streak`, `is_resolved`, last wrong pick) |
| `quiz_sessions` | `session_id` | Practice quiz and timed exam sessions (`mode`, filters, timer limits, elapsed seconds, scores) |
| `quiz_attempts` | `attempt_id` | Per-question attempt state (`displayed_order_json`, `selected_indices_json`, `is_correct`, `is_flagged`) |
| `daily_practice_activity` | `date_iso` | Daily activity counters driving streak calculations and the 14-day analytics chart |
| `database_metadata` | `meta_key` | Local verification status (`initial_import_completed`, verified subject counts, timestamp) |

---

## Key Integrity & Query Highlights

- **Referential Integrity**: Deleting/updating a `subject` cascades cleanly to `questions`, and deleting a `question` cascades to `question_options`, `bookmarks`, `incorrect_questions`, and `quiz_attempts` (`ON DELETE CASCADE`).
- **Unique Composite Constraints**:
  - `question_options(question_id, option_index)`
  - `quiz_attempts(session_id, question_order)`
- **Indices for Fast Offline Queries**:
  - `questions`: indexed on `subject_name`, `chapter_name`, `(subject_name, chapter_name)`, `key_corrected`, and `is_bundled`.
  - `incorrect_questions`: indexed on `is_resolved` and `last_wrong_at`.
  - `quiz_sessions`: indexed on `mode`, `is_completed`, and `started_at`.
  - `quiz_attempts`: indexed on `session_id` and `question_id`.
