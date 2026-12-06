# Data Preparation & Verification Pipeline

All 1,434 MCQs in this repository were derived directly from the three uploaded PDF files in [`pdfs/`](../pdfs/) and processed deterministically via the Python scripts in [`scripts/`](../scripts/).

---

## 1. Source PDFs

| File | Pages | Raw Subject | Verified Count |
| --- | ---: | --- | ---: |
| [`pdfs/EAR_pool.pdf`](../pdfs/EAR_pool.pdf) | 71 | Ear | 437 |
| [`pdfs/NOSE_pool.pdf`](../pdfs/NOSE_pool.pdf) | 61 | Nose | 382 |
| [`pdfs/THROAT_pool.pdf`](../pdfs/THROAT_pool.pdf) | 94 | Throat | 615 |

---

## 2. Extraction, Cleaning & Deduplication

1. **Low-Level PDF Content Extraction (`scripts/extract_pdfs.py`)**
   - Decodes PDF objects, `/ObjStm` object streams, FlateDecode content streams, `/ToUnicode` CMaps, and graphics color/font state (`rg`/`RG`, font descriptor flags, bold fonts, Symbol font encoding).
   - Preserves run-level color metadata so black stems/options are distinguishable from colored student annotations (`maroon`, `blue`, `green`) and red section headers, and detects starred (`*`) or highlighted answer keys accurately.

2. **Visual Line Parsing (`scripts/parse_mcqs.py`)**
   - Groups text runs into visual lines to preserve multi-line stems, option boundaries (`a.` / `b.` / `c.` / `d.` / `e.`), inline starred markers (`*`), and separated PDF notes.

3. **Normalization & Deduplication (`scripts/clean_parsed.py`, `scripts/audit_raw.py`)**
   - Strips non-stem student parentheticals while whitelisting medically meaningful parenthetical clarifications and exam institution tags (`(IMDC)`, `(HBS)`, `(UHS)`, etc.).
   - Removes **2 boundary-page duplicate questions** across adjacent PDFs:
     - Overlap between `EAR_pool.pdf` page 71 and `NOSE_pool.pdf` page 1
     - Overlap between `NOSE_pool.pdf` page 61 and `THROAT_pool.pdf` page 1
   - Restores **3 source-truncated items**: `NOSE-376`, `THROAT-361`, and `THROAT-363`.
   - Applies **22** stem typo fixes and **12** option typo fixes without altering intended clinical meaning.

---

## 3. Medical Verification & Key Corrections

Every item in the cleaned pool was audited against standard otolaryngology guidelines and textbooks (e.g., Dhingra, Scott-Brown):
- **114 original PDF answer keys** were corrected where the PDF starred an incorrect option, omitted/misplaced a marker, or had conflicting markings (Ear: **21**, Nose: **31**, Throat: **62**).
- Every question includes a concise clinical explanation stored in `explanation`, while preserving `pdf_starred_indices` alongside `correct_indices` (`changed: true`) so learners can transparently inspect any discrepancy vs the original PDF.
- **`THROAT-197`** is retained as multi-select (`is_single_select = false`, correct indices `[4, 5, 6]`).
- **67 questions** containing order-dependent options (`"All of the above"`, `"None of the above"`, `"Both a & b"`, etc.) are flagged `shuffle_answers = false` so quizzes never scramble positional references.

Full question-by-question documentation is published in [`dataset/corrections_report.md`](../dataset/corrections_report.md).

---

## 4. Clinical Chapter Classification (17 Chapters)

[`scripts/classify_chapters.py`](../scripts/classify_chapters.py) assigns each verified MCQ to one of **17 subject-aligned chapters**:

| Subject | Chapter | Question Count |
| --- | --- | ---: |
| **Ear** | Inner Ear, Vestibular & Audiology | 197 |
| **Ear** | Chronic Otitis Media & Complications | 70 |
| **Ear** | Facial Nerve & Otalgia | 64 |
| **Ear** | External Ear & Auditory Canal | 41 |
| **Ear** | Tympanic Membrane, Middle Ear & Eustachian Tube | 31 |
| **Ear** | Acute & Serous Otitis Media | 24 |
| **Ear** | Cross-Topic & General Otology | 10 |
| **Nose** | Nasal Polyps & Sinonasal Tumors | 126 |
| **Nose** | Paranasal Sinuses & Sinusitis | 89 |
| **Nose** | Epistaxis, Trauma & CSF Rhinorrhea | 64 |
| **Nose** | Rhinitis & Granulomatous Diseases | 50 |
| **Nose** | Nasal Anatomy, Septum & Choanal Atresia | 38 |
| **Nose** | Cross-Topic & General Rhinology | 15 |
| **Throat** | Larynx, Voice & Airway Management | 312 |
| **Throat** | Pharynx, Tonsils & Adenoids | 184 |
| **Throat** | Oral Cavity & Salivary Glands | 60 |
| **Throat** | Esophagus, Neck Masses & Cross-Topic ENT | 59 |

---

## 5. Export Artifacts

- **Moodle XML (`scripts/build_moodle_xml.py`, `scripts/validate_moodle_xml.py`)**: Exports [`dataset/ent_mcqs_moodle_pool.xml`](../dataset/ent_mcqs_moodle_pool.xml) with valid XML 1.0 character sanitization, Moodle percentage fractions (`100` for single-select, exact fractions for multi-select), `<shuffleanswers>` flags, and `<generalfeedback>` HTML banners marking corrected items.
- **Pre-Populated Room DB (`scripts/build_prepopulated_db.py`)**: Reads Room's generated schema [`1.json`](../android-app/app/schemas/com.entprep.offline.data.local.EntDatabase/1.json), inserts all subjects, questions, normalized options, and metadata, and writes Room's `room_master_table` `identity_hash` directly into [`ent_mcq_bank.db`](../android-app/app/src/main/assets/databases/ent_mcq_bank.db).
