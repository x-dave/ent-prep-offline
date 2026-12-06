import json
import sqlite3
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import classify_chapters as cc

REPO_ROOT = Path(__file__).resolve().parent.parent
VERIFIED_JSON = REPO_ROOT / "dataset" / "ent_mcqs_verified.json"
APP_DIR = REPO_ROOT / "android-app" / "app"
SCHEMA_JSON = APP_DIR / "schemas" / "com.entprep.offline.data.local.EntDatabase" / "1.json"
ASSETS_DIR = APP_DIR / "src" / "main" / "assets"
ASSET_JSON = ASSETS_DIR / "ent_mcqs_verified.json"
ASSET_DB = ASSETS_DIR / "databases" / "ent_mcq_bank.db"


def main():
    raw = json.loads(VERIFIED_JSON.read_text(encoding="utf-8"))
    schema = json.loads(SCHEMA_JSON.read_text(encoding="utf-8"))["database"]

    # Enrich each MCQ with its classified ENT chapter
    enriched = []
    sec_counters = {"Ear": 0, "Nose": 0, "Throat": 0}
    for idx, q in enumerate(raw):
        sec = q["section"]
        sec_counters[sec] = sec_counters.get(sec, 0) + 1
        ch = cc.classify(q)
        item = dict(q)
        item["chapter"] = ch
        enriched.append(item)

    assert sec_counters["Ear"] == 437, sec_counters
    assert sec_counters["Nose"] == 382, sec_counters
    assert sec_counters["Throat"] == 615, sec_counters
    assert len(enriched) == 1434

    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    ASSET_DB.parent.mkdir(parents=True, exist_ok=True)
    ASSET_JSON.write_text(json.dumps(enriched, ensure_ascii=False, indent=2), encoding="utf-8")

    if ASSET_DB.exists():
        ASSET_DB.unlink()

    conn = sqlite3.connect(str(ASSET_DB))
    cur = conn.cursor()
    cur.execute("PRAGMA journal_mode=DELETE;")
    cur.execute("PRAGMA foreign_keys=ON;")
    cur.execute(f"PRAGMA user_version={schema['version']};")

    # Execute exact Room table and index DDL from 1.json
    for ent in schema["entities"]:
        tname = ent["tableName"]
        cur.execute(ent["createSql"].replace("${TABLE_NAME}", tname))
        for idx_def in ent.get("indices", []):
            cur.execute(idx_def["createSql"].replace("${TABLE_NAME}", tname))

    for sq in schema["setupQueries"]:
        cur.execute(sq)

    now_ms = int(time.time() * 1000)

    subjects = [
        ("Ear", "Otology, Neurotology, Audiology, Tympanic Membrane, Mastoid & Facial Nerve (437 Verified MCQs)", 1, 1, now_ms),
        ("Nose", "Rhinology, Paranasal Sinuses, Epistaxis, Trauma, Septum & Sinonasal Tumors (382 Verified MCQs)", 2, 1, now_ms),
        ("Throat", "Laryngology, Pharynx, Tonsils, Oral Cavity, Salivary Glands, Esophagus & Neck (615 Verified MCQs)", 3, 1, now_ms),
    ]
    cur.executemany(
        "INSERT INTO subjects (name, description, sort_order, is_bundled, created_at) VALUES (?, ?, ?, ?, ?)",
        subjects,
    )

    q_rows = []
    opt_rows = []
    sort_per_sec = {"Ear": 0, "Nose": 0, "Throat": 0}
    for q in enriched:
        sec = q["section"]
        sort_per_sec[sec] += 1
        correct_set = set(q["correct_indices"])
        q_rows.append((
            q["id"],
            sec,
            q["chapter"],
            q["orig_num"],
            int(q["page"]),
            q["title"],
            q["stem"],
            json.dumps(q["options"], ensure_ascii=False),
            json.dumps(q["correct_indices"]),
            json.dumps(q["pdf_starred_indices"]),
            1 if q["key_corrected"] else 0,
            1 if q["single"] else 0,
            1 if q["shuffleanswers"] else 0,
            q["explanation"],
            q["generalfeedback_html"],
            json.dumps(q["source_tags"], ensure_ascii=False),
            json.dumps(q["tags"], ensure_ascii=False),
            "bundled",
            1,
            sort_per_sec[sec],
            now_ms,
        ))
        for oi, opt_text in enumerate(q["options"]):
            opt_rows.append((
                q["id"],
                oi,
                opt_text,
                1 if oi in correct_set else 0,
            ))

    cur.executemany(
        """
        INSERT INTO questions (
            id, subject_name, chapter_name, orig_num, page, title, stem,
            options_json, correct_indices_json, pdf_starred_indices_json,
            key_corrected, is_single_select, shuffle_answers, explanation,
            general_feedback_html, source_tags_json, tags_json, source_bank,
            is_bundled, sort_index, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        q_rows,
    )

    cur.executemany(
        "INSERT INTO question_options (question_id, option_index, option_text, is_correct) VALUES (?, ?, ?, ?)",
        opt_rows,
    )

    meta_rows = [
        ("bundled_version", "1"),
        ("expected_ear_count", "437"),
        ("expected_nose_count", "382"),
        ("expected_throat_count", "615"),
        ("expected_total_count", "1434"),
        ("schema_identity_hash", schema["identityHash"]),
        ("storage_mode", "100% Local Room SQLite"),
        ("initial_import_completed", "false"),
    ]
    cur.executemany(
        "INSERT INTO database_metadata (meta_key, meta_value) VALUES (?, ?)",
        meta_rows,
    )

    conn.commit()
    cur.execute("VACUUM;")
    conn.close()

    # Verify DB integrity and counts
    vconn = sqlite3.connect(str(ASSET_DB))
    vcur = vconn.cursor()
    total_q = vcur.execute("SELECT COUNT(*) FROM questions").fetchone()[0]
    total_opt = vcur.execute("SELECT COUNT(*) FROM question_options").fetchone()[0]
    by_sub = dict(vcur.execute("SELECT subject_name, COUNT(*) FROM questions GROUP BY subject_name").fetchall())
    uv = vcur.execute("PRAGMA user_version").fetchone()[0]
    ih = vcur.execute("SELECT identity_hash FROM room_master_table WHERE id=42").fetchone()[0]
    vconn.close()

    print(f"Created bundled asset JSON: {ASSET_JSON} ({ASSET_JSON.stat().st_size:,} bytes)")
    print(f"Created pre-populated Room DB: {ASSET_DB} ({ASSET_DB.stat().st_size:,} bytes)")
    print(f"Verified DB: total_q={total_q}, total_opts={total_opt}, by_sub={by_sub}, user_version={uv}, identity_hash={ih}")


if __name__ == "__main__":
    main()
