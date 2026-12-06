import json
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
SCRATCH = REPO_ROOT / "scripts" / "work"
qs = json.loads((SCRATCH / "cleaned_mcqs.json").read_text(encoding="utf-8"))
bdir = SCRATCH / "batches18"
bdir.mkdir(exist_ok=True)

sz = 80
n = (len(qs) + sz - 1) // sz
for i in range(n):
    chunk = qs[i * sz : (i + 1) * sz]
    p = bdir / f"batch_{i+1:02d}.json"
    p.write_text(json.dumps(chunk, ensure_ascii=False, indent=2), encoding="utf-8")
    lines = []
    for q in chunk:
        lines.append(f"{q['id']} (orig {q['section']} #{q['orig_num']}): {q['stem']}")
        for oi, opt in enumerate(q["options"]):
            st = " [PDF*]" if oi in q["pdf_starred_indices"] else ""
            lines.append(f"  [{oi}] {opt}{st}")
        if q["pdf_notes"]:
            lines.append("  PDF_NOTES: " + " | ".join(q["pdf_notes"]))
    txt = "\n".join(lines)
    (bdir / f"batch_{i+1:02d}.txt").write_text(txt, encoding="utf-8")
    print(f"batch_{i+1:02d}: {len(chunk):2d} Qs ({chunk[0]['id']}..{chunk[-1]['id']}), compact_chars={len(txt)}")
