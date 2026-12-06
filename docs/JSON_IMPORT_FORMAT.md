# Local JSON Question Bank Import & Backup Formats

ENT Prep supports two local JSON workflows using Android's system file picker (Storage Access Framework) with zero network access:

---

## 1. Importing Additional Question Banks (`JsonBankImporter`)

Navigate to **Settings -> Import Local JSON Question Bank -> Choose JSON File to Import**.

`JsonBankImporter` accepts either:
- A JSON object envelope containing `"subject"`, optional `"description"`, and `"questions": [...]`, **or**
- A top-level JSON array of question objects (`[...]`).

### Supported Question Fields

| Field | Required | Accepted Aliases / Notes |
| --- | :---: | --- |
| `id` | Optional | Auto-generated UUID-based ID if omitted; duplicate existing IDs in Room are skipped safely |
| `subject` | Optional | Alias `section`; defaults to envelope `"subject"` or `"Custom ENT"` |
| `chapter` | Optional | Defaults to `"General"` |
| `stem` | **Yes** | Question prompt text |
| `options` | **Yes** | Non-empty JSON array of option strings (2+ options) |
| `correct_indices` | **Yes*** | 0-based array of correct option indices. Alternatively provide `correct_index` (single integer) or 1-based letter/letter-index only if mapped to 0-based |
| `explanation` | Optional | Defaults to `"No explanation provided."` |
| `source_tags` | Optional | Array of tags (e.g., `["IMDC", "2026"]`) |
| `shuffle_answers` | Optional | Boolean (auto-set to `false` if options contain `"All/None/Both of the above"`) |

### Sample Custom Question Bank JSON

```json
{
  "subject": "Head & Neck Oncology",
  "description": "Custom local ENT question bank",
  "questions": [
    {
      "id": "HNO-001",
      "subject": "Head & Neck Oncology",
      "chapter": "Salivary Gland Tumors",
      "stem": "What is the most common benign neoplasm of the parotid gland?",
      "options": [
        "Pleomorphic adenoma",
        "Warthin tumor",
        "Mucoepidermoid carcinoma",
        "Adenoid cystic carcinoma"
      ],
      "correct_indices": [0],
      "explanation": "Pleomorphic adenoma (benign mixed tumor) accounts for roughly 80% of benign parotid tumors.",
      "source_tags": ["Local Review"]
    }
  ]
}
```

---

## 2. Local Backup & Restore (`BackupManager`)

Navigate to **Settings -> Local Backup & Restore**:
- **Save Backup** writes a formatted JSON payload (`schemaVersion = 1`) containing:
  - Locally imported custom subjects, custom questions, and options
  - All bookmarks and personal study notes
  - Incorrect questions history and mastery status
  - Quiz & timed exam sessions and per-question attempts
  - Daily practice activity & streak history
  - App settings (`AppSettings`: theme mode, practice feedback, shuffle setting, default timed exam count/duration)
- **Restore File** reads a previously saved JSON backup via SAF and merges all records transactionally into local Room SQLite + DataStore without clearing the bundled 1,434 verified MCQs.
