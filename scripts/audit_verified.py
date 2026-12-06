import json
import re
from collections import defaultdict
from difflib import SequenceMatcher
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
SCRATCH = REPO_ROOT / "scripts" / "work"
cleaned = json.loads((SCRATCH / "cleaned_mcqs.json").read_text(encoding="utf-8"))
by_id = {q["id"]: q for q in cleaned}

verified_map = {}
for vf in sorted((SCRATCH / "verified").glob("batch_*_verified.json")):
    data = json.loads(vf.read_text(encoding="utf-8"))
    for r in data["results"]:
        verified_map[r["id"]] = r

print(f"Cleaned: {len(cleaned)}, Verified: {len(verified_map)}")
missing = [q["id"] for q in cleaned if q["id"] not in verified_map]
print("Missing:", missing)

# 1. Integrity checks
invalid_idx = []
flag_mismatch = []
multi_ans = []
stem_fixes = []
opt_fixes = []
changes = []

for q in cleaned:
    r = verified_map[q["id"]]
    ci = r["correct_indices"]
    n = len(q["options"])
    if not ci or any((not isinstance(i, int) or i < 0 or i >= n) for i in ci):
        invalid_idx.append((q["id"], ci, n))
    actually_changed = sorted(ci) != sorted(q["pdf_starred_indices"])
    if actually_changed != bool(r.get("changed")):
        flag_mismatch.append((q["id"], q["pdf_starred_indices"], ci, r.get("changed")))
    if len(ci) > 1:
        multi_ans.append((q["id"], q["stem"][:70], ci))
    if r.get("stem_fix", "").strip():
        stem_fixes.append((q["id"], q["stem"], r["stem_fix"].strip()))
    if r.get("option_fix", "").strip():
        opt_fixes.append((q["id"], q["options"], r["option_fix"].strip()))
    if actually_changed:
        changes.append((q, r))

print(f"\nInvalid indices: {invalid_idx}")
print(f"Flag mismatches: {flag_mismatch}")
print(f"Multi-answer questions: {multi_ans}")
print(f"Stem fixes ({len(stem_fixes)}):")
for qid, old_s, new_s in stem_fixes:
    print(f"  {qid}:\n    OLD: {old_s}\n    NEW: {new_s}")
print(f"\nOption fixes ({len(opt_fixes)}):")
for qid, opts, ofix in opt_fixes:
    print(f"  {qid}: {ofix} | orig={opts}")

# 2. Dump all changes to a readable report file
lines = [f"TOTAL ACTUALLY CHANGED: {len(changes)}\n"]
for q, r in changes:
    pdf_txt = [f"[{i}] {q['options'][i]}" for i in q["pdf_starred_indices"] if i < len(q["options"])]
    new_txt = [f"[{i}] {q['options'][i]}" for i in r["correct_indices"] if i < len(q["options"])]
    lines.append(f"{q['id']} (orig {q['section']} #{q['orig_num']} p.{q['page']}): {q['stem']}")
    for oi, opt in enumerate(q["options"]):
        mark = ""
        if oi in q["pdf_starred_indices"]:
            mark += " [PDF*]"
        if oi in r["correct_indices"]:
            mark += " [NEW*]"
        lines.append(f"    [{oi}] {opt}{mark}")
    lines.append(f"    EXP: {r['explanation']}")
    if q["pdf_notes"]:
        lines.append(f"    PDF_NOTES: {' | '.join(q['pdf_notes'])}")
    lines.append("")

(SCRATCH / "all_changes_audit.txt").write_text("\n".join(lines), encoding="utf-8")
print(f"\nWrote {len(changes)} changes to all_changes_audit.txt")

# 3. Cross-check duplicate / near-duplicate questions for consistency!
def norm_text(s):
    s = re.sub(r"\((HBS|IMDC|RIHS|FMDC|YMDC)[/\w\s]*\)", "", s)
    s = re.sub(r"[^a-z0-9\s]", " ", s.lower())
    s = re.sub(r"\s+", " ", s).strip()
    return s

# Build normalized stem signatures and compare within same first-word/token buckets or full O(N^2) with quick filter
norms = []
for q in cleaned:
    r = verified_map[q["id"]]
    ns = norm_text(q["stem"])
    ans_texts = sorted(norm_text(q["options"][i]) for i in r["correct_indices"] if i < len(q["options"]))
    opt_set = set(norm_text(o) for o in q["options"])
    norms.append((q, r, ns, ans_texts, opt_set))

conflicts = []
for i in range(len(norms)):
    q1, r1, ns1, a1, os1 = norms[i]
    toks1 = set(ns1.split())
    if len(toks1) < 3:
        continue
    for j in range(i + 1, len(norms)):
        q2, r2, ns2, a2, os2 = norms[j]
        toks2 = set(ns2.split())
        # Quick Jaccard filter
        inter = len(toks1 & toks2)
        union = len(toks1 | toks2)
        if inter / max(union, 1) < 0.65:
            continue
        ratio = SequenceMatcher(None, ns1, ns2).ratio()
        if ratio < 0.78:
            continue
        # Compare answers — flag if different AND both answers exist in overlapping options or don't match
        if a1 != a2:
            # Check if they share at least 2 options (so it's not a "different options" variant like Nose 12 vs 13)
            shared_opts = len(os1 & os2)
            if shared_opts >= 2:
                conflicts.append((ratio, shared_opts, q1, r1, q2, r2))

print(f"\nCross-check duplicate conflicts found: {len(conflicts)}")
conf_lines = []
for ratio, sh, q1, r1, q2, r2 in sorted(conflicts, key=lambda x: -x[0]):
    a1 = [q1["options"][i] for i in r1["correct_indices"]]
    a2 = [q2["options"][i] for i in r2["correct_indices"]]
    s = (
        f"SIM={ratio:.2f} shared_opts={sh}: {q1['id']} vs {q2['id']}\n"
        f"  {q1['id']} ({q1['section']} #{q1['orig_num']}): {q1['stem']}\n"
        f"    OPTS: {q1['options']}\n"
        f"    ANS1: {a1} (pdf={q1['pdf_starred_indices']}, new={r1['correct_indices']}) | {r1['explanation']}\n"
        f"  {q2['id']} ({q2['section']} #{q2['orig_num']}): {q2['stem']}\n"
        f"    OPTS: {q2['options']}\n"
        f"    ANS2: {a2} (pdf={q2['pdf_starred_indices']}, new={r2['correct_indices']}) | {r2['explanation']}\n"
    )
    conf_lines.append(s)

(SCRATCH / "duplicate_conflicts.txt").write_text("\n".join(conf_lines), encoding="utf-8")
print("Wrote duplicate_conflicts.txt")
