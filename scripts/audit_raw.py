import json
import re
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
SCRATCH_DIR = REPO_ROOT / "scripts" / "work"
qs = json.loads((SCRATCH_DIR / "parsed_raw.json").read_text(encoding="utf-8"))

print("=== 1. Non-ASCII / suspicious characters ===")
non_ascii = {}
for q in qs:
    texts = [q["stem"]] + [o["text"] for o in q["options"]] + q["notes"]
    for t in texts:
        for ch in t:
            if ord(ch) > 127:
                non_ascii.setdefault(ch, set()).add(f"{q['section']}-{q['orig_num']}")
for ch, refs in sorted(non_ascii.items(), key=lambda x: ord(x[0])):
    sample = sorted(refs)[:5]
    print(f"  U+{ord(ch):04X} {ch!r} count={len(refs)} sample={sample}")

print("\n=== 2. Options with leading letter prefixes (a./b./c./d./e./h.) ===")
for q in qs:
    for oi, o in enumerate(q["options"]):
        if re.match(r"^[a-hA-H]\.\s+", o["text"]):
            print(f"  {q['section']}-{q['orig_num']} opt[{oi}]: {o['text']!r}")

print("\n=== 3. Options starting lowercase or looking like split continuations ===")
for q in qs:
    for oi, o in enumerate(q["options"]):
        t = o["text"]
        # Check if previous option ended with 'and', 'or', 'of', 'air', etc., or current is very short fragment
        if oi > 0:
            prev = q["options"][oi - 1]["text"]
            if re.search(r"\b(and|or|to|of|for|air|vasoconstrictive)$", prev, re.I):
                print(f"  SPLIT? {q['section']}-{q['orig_num']} opt[{oi-1}]={prev!r} | opt[{oi}]={t!r}")

print("\n=== 4. Questions with < 4 or > 5 options or != 1 star ===")
for q in qs:
    if len(q["options"]) < 4 or len(q["options"]) > 5 or len(q["starred_indices"]) != 1:
        print(f"  {q['section']}-{q['orig_num']} (p{q['page']}) opts={len(q['options'])} stars={q['starred_indices']}")
        print(f"    STEM: {q['stem']}")
        for oi, o in enumerate(q["options"]):
            print(f"      [{oi}]{'*' if o['starred'] else ' '} {o['text']}  {{note: {o['colored_note']}}}")

print("\n=== 5. Duplicate options within same question ===")
for q in qs:
    seen = {}
    for oi, o in enumerate(q["options"]):
        norm = o["text"].lower().strip(" .")
        if norm in seen:
            print(f"  DUP OPT {q['section']}-{q['orig_num']} (p{q['page']}): [{seen[norm]}] vs [{oi}] = {o['text']!r}")
        seen[norm] = oi

print("\n=== 6. Stems with text after '?' that might be a swallowed option ===")
for q in qs:
    m = re.search(r"\?\s*(.+)$", q["stem"])
    if m:
        after = m.group(1).strip()
        # Ignore just source tags like (HBS), (IMDC), (RIHS/FMDC)
        if not re.fullmatch(r"\([A-Z/\s]+\)", after):
            print(f"  AFTER ? {q['section']}-{q['orig_num']} (p{q['page']}, {len(q['options'])} opts): ...? {after!r}")

print("\n=== 7. Options with black parenthetical text (potential student notes) ===")
cnt_paren = 0
for q in qs:
    for oi, o in enumerate(q["options"]):
        if "(" in o["text"]:
            cnt_paren += 1
            print(f"  PAREN {q['section']}-{q['orig_num']} opt[{oi}]: {o['text']!r}")
print(f"Total black parenthetical options: {cnt_paren}")
