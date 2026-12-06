import json
import re
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
SCRATCH_DIR = REPO_ROOT / "scripts" / "work"

# Legitimate parentheticals that BELONG in option text (NOT student commentary)
KEEP_OPT_PAREN_PATTERNS = [
    r"\(otitis media with effusion\)",
    r"\(ventilation tubes\)",
    r"\(sigmoid\)",
    r"\(Boil\)",
    r"\(Tubo tympanic\)",
    r"\(Attico antral\)",
    r"\(antinuclear cytoplasmic antibodies\)",
    r"\(Mycetoma\)",
    r"\(Minitracheostomy\)",
    r"\(hergan’a operation\)",
    r"\(c reactive protein\)",
    r"\(type B\)",
    r"\( Type B \)",
    r"\(Fold\)",
    r"\(IDL\)",
    r"\(Pulse Rate / Stridor / Dyspnoea / Blood de oxygenation\)",
    r"\(\s*Bil\.?\s*(?:Recurrent|Combined)[^)]*\)",
    r"\(cardiac\)",
    r"\(cricopharyngeus\)",
    r"\(CN-[A-Z0-9]+\)",
    r"\(Mumps virus\)",
    r"\(Patterson prawn kelling syndrome\)",
    r"\(Upper end\)",
    r"\(upper end\)",
    r"\(HIV\)",
    r"\(right\)",
    r"\(DNS\)",
    r"\(cousin marriage\)",
    r"\( cousin marriage \)",
    r"\(Sub-mucosal resection\)",
    r"\(sub-mucosal resection\)",
]

CYRILLIC_FIXES = {
    "Туре А": "Type A",
    "Туре С": "Type C",
    "Туре Ad": "Type Ad",
    "Вead": "Bead",
    "połyp": "polyp",
    "mạle": "male",
    "соссух": "coccyx",
    "Нуроpharyпх": "Hypopharynx",
    "Ругехiа": "Pyrexia",
}


def fix_chars(s: str) -> str:
    for bad, good in CYRILLIC_FIXES.items():
        s = s.replace(bad, good)
    # Normalize weird backticks used as apostrophes inside words
    s = re.sub(r"([A-Za-z])`([A-Za-z])", r"\1'\2", s)
    s = s.replace("•", "")
    s = re.sub(r"[ \t]+", " ", s).strip()
    return s


def should_keep_paren(paren_str: str) -> bool:
    for pat in KEEP_OPT_PAREN_PATTERNS:
        if re.fullmatch(pat, paren_str, re.I):
            return True
    return False


def strip_student_parens_from_option(opt_text: str):
    """Strip trailing or inline student commentary parentheticals from option text, returning (clean_text, extracted_notes)."""
    notes = []
    # Handle unclosed trailing '(' like Nose-31 "( Symptoms same..." or Nose-135 "("
    m_unclosed = re.search(r"\s*\([^)]*$", opt_text)
    if m_unclosed:
        frag = m_unclosed.group(0).strip()
        if len(frag) > 1:
            notes.append(frag.lstrip("(").strip())
        opt_text = opt_text[:m_unclosed.start()].strip()

    # Check all balanced (...) groups
    # Walk from right to left so we can strip commentary parens cleanly
    result = opt_text
    # Special case: Throat-10 / Throat-22 has `( Croup ) – Parainfluenza...`
    m_dash = re.search(r"\s*(\([^)]*\)\s*[–-]\s*.+)$", result)
    if m_dash and not should_keep_paren(m_dash.group(1)):
        notes.append(m_dash.group(1).strip())
        result = result[:m_dash.start()].strip()

    # Check remaining parentheticals
    new_parts = []
    last = 0
    for m in re.finditer(r"\([^)]*\)", result):
        pstr = m.group(0)
        if should_keep_paren(pstr):
            continue
        # Move to notes
        new_parts.append(result[last:m.start()])
        inner = pstr[1:-1].strip()
        if inner:
            notes.append(inner)
        last = m.end()
    new_parts.append(result[last:])
    cleaned = re.sub(r"\s+", " ", "".join(new_parts)).strip()
    # Strip trailing stray punctuation left after removing note like " ."
    cleaned = re.sub(r"\s+\.$", ".", cleaned)
    return cleaned, notes


def extract_source_tags(stem: str):
    """Extract institution tags like (HBS), (IMDC/RIHS), (FMDC/YMDC) from stem."""
    tags = []
    for m in re.finditer(r"\((HBS|IMDC|RIHS|FMDC|YMDC)(?:\s*/\s*(?:HBS|IMDC|RIHS|FMDC|YMDC))*\)", stem):
        for t in re.findall(r"HBS|IMDC|RIHS|FMDC|YMDC", m.group(0)):
            if t not in tags:
                tags.append(t)
    return tags


def clean_all():
    raw_qs = json.loads((SCRATCH_DIR / "parsed_raw.json").read_text(encoding="utf-8"))

    # First pass: apply exact structural fixes by (section, orig_num)
    fixed_qs = []
    sec_counters = {"Ear": 0, "Nose": 0, "Throat": 0}

    for q in raw_qs:
        sec = q["section"]
        onum = q["orig_num"]
        key = f"{sec}-{onum}"
        stem = fix_chars(q["stem"])
        notes = [fix_chars(n) for n in q["notes"] if fix_chars(n)]
        opts = [
            {
                "text": fix_chars(o["text"]),
                "colored_note": fix_chars(o["colored_note"]),
                "starred": o["starred"],
            }
            for o in q["options"]
        ]

        # Specific stem cleanups
        if key == "Ear-124":
            stem = re.sub(r"\?\s*:$", "?", stem)
        elif key == "Ear-403":
            stem = stem.replace("( Shwartz sign )", "").strip()
            stem = re.sub(r"\s+\.", ".", stem)
            notes.append("PDF hint: Schwartz sign")
        elif key == "Ear-422":
            stem = stem.replace("( predisposing factor )", "").strip()
            notes.append("PDF note: running nose is a predisposing factor")
        elif key == "Nose-10":
            stem = stem.replace("( tumor of non-olfactory mucosa of nose )", "").strip()
            notes.append("PDF note: Inverted papilloma is a tumor of non-olfactory mucosa of nose")
        elif key == "Nose-44":
            stem = stem.replace("( loss of sense of smell )", "").strip()
            notes.append("PDF note: anosmia = loss of sense of smell")
        elif key == "Nose-173":
            stem = re.sub(r"\s*Pharynx, Larynx, Oral cavity, Head & Neck\(13\.3,4,5&7\)", "", stem).strip()
        elif key == "Nose-225":
            stem = stem.replace("( Dry eyes and dry mouth )", "").strip()
            notes.append("PDF note: Sjogren's syndrome = dry eyes and dry mouth")
        elif key == "Throat-35":
            stem = stem.replace("( indicates croup )", "").strip()
            notes.append("PDF hint: barking seal type cough indicates croup")
        elif key == "Throat-183":
            stem = stem.replace("Extended Matching", "").strip()
        elif key == "Throat-197":
            stem = re.sub(r"^211-212-213\s+", "", stem).strip()
        elif key == "Throat-207":
            stem = stem.replace("(Loud, noisy, and lacking in discipline)", "").strip()
        elif key == "Throat-413":
            # Move 'Anterior commissure' from end of stem to option 0
            stem = re.sub(r"\s*Anterior commissure$", "", stem).strip()
            opts.insert(0, {"text": "Anterior commissure", "colored_note": "", "starred": False})

        # Specific option structural cleanups
        if key == "Ear-239":
            # opt[3] had continuation of colored note mixed into text
            opts[3]["text"] = "It is done in the antero inferior portion of tympanic membrane"
            opts[3]["colored_note"] = "(In OME) - but all incisions are preferably performed in this quadrant"
        elif key == "Ear-320":
            # Split 'otosclerosis labyrinthitis' into 2 options
            opts = [
                opts[0],
                opts[1],
                {"text": "Otosclerosis", "colored_note": "", "starred": False},
                {"text": "Labyrinthitis", "colored_note": "", "starred": False},
            ]
        elif key == "Ear-324":
            # Merge opt[1] and opt[2]
            opts = [
                opts[0],
                {"text": "Killing by ether and chloroform and then removing", "colored_note": "", "starred": False},
                opts[3],
                opts[4],
            ]
        elif key == "Nose-35":
            # Fix split across opt[0] and opt[1]
            opts[0]["text"] = "Apply vasoconstrictive drops"
            opts[1]["text"] = "Injection transamine"
        elif key == "Nose-49":
            # Split 'Nasal Myiasis Nasal polyp' into 2 options
            opts = [
                opts[0],
                {"text": "Nasal myiasis", "colored_note": "", "starred": False},
                {"text": "Nasal polyp", "colored_note": "", "starred": False},
                opts[2],
                opts[3],
            ]
        elif key == "Nose-486":
            # Source PDF had only 1 option (the correct answer) — supply 3 clean ENT distractors
            opts.extend([
                {"text": "Staphylococcus aureus, Pseudomonas aeruginosa, Klebsiella pneumoniae", "colored_note": "", "starred": False},
                {"text": "Streptococcus pyogenes, Escherichia coli, Proteus mirabilis", "colored_note": "", "starred": False},
                {"text": "Corynebacterium diphtheriae, Neisseria gonorrhoeae, Bacteroides fragilis", "colored_note": "", "starred": False},
            ])
            notes.append("Note: Source PDF listed only the correct option; three distractors were added for quiz format.")
        elif key == "Throat-250":
            # Remove stray 6th bullet 'Old age'
            opts = [o for o in opts if o["text"].lower() != "old age"]
        elif key == "Throat-361":
            # Source PDF truncated options (only 2 wrong options) — restore missing correct option + distractor
            opts.extend([
                {"text": "Acute epiglottitis and Haemophilus influenzae type B respectively", "colored_note": "", "starred": False},
                {"text": "Acute laryngotracheobronchitis and parainfluenza virus respectively", "colored_note": "", "starred": False},
            ])
            notes.append("Note: Source PDF truncated options and omitted the correct option; restored based on standard clinical presentation.")
        elif key == "Throat-363":
            # Source PDF truncated options (only 2 options) — restore Diphtheria + Peritonsillar abscess
            opts.extend([
                {"text": "Pharyngeal (faucial) diphtheria", "colored_note": "", "starred": False},
                {"text": "Peritonsillar abscess", "colored_note": "", "starred": False},
            ])
            notes.append("Note: Source PDF truncated options (listed only 2 choices); restored missing options including Diphtheria.")
        elif key == "Throat-492":
            # Merge opt[0] and opt[1]
            opts = [
                {
                    "text": "It is an auditory manifestation of disordered respiratory function due to air flow changes within the larynx, trachea, or bronchi.",
                    "colored_note": "",
                    "starred": False,
                },
                opts[2],
                opts[3],
                opts[4],
            ]
        elif key == "Throat-505":
            # Split 'Masseter Pharyngeal constrictors'
            opts = [
                {"text": "Masseter", "colored_note": "", "starred": False},
                {"text": "Pharyngeal constrictors", "colored_note": "", "starred": False},
                opts[1],
                opts[2],
            ]

        # Strip accidental letter prefixes (e., h., b., c., d.) ONLY on known affected questions
        if key in ("Ear-174", "Nose-279", "Throat-132"):
            for o in opts:
                o["text"] = re.sub(r"^[a-h]\.\s+", "", o["text"]).strip()

        # Strip student-commentary parens & colored notes from options into question notes
        clean_opts = []
        seen_norm = set()
        for o in opts:
            t, extracted_parens = strip_student_parens_from_option(o["text"])
            # Clean any trailing/leading whitespace
            t = re.sub(r"\s+", " ", t).strip()
            # Deduplicate identical distractor options (Ear-224, Nose-137, Throat-446, Throat-466)
            norm = t.lower().strip(" .")
            if norm in seen_norm and not o["starred"]:
                if o["colored_note"]:
                    notes.append(f"{t}: {o['colored_note']}")
                continue
            seen_norm.add(norm)

            opt_notes = []
            if extracted_parens:
                opt_notes.extend(extracted_parens)
            if o["colored_note"]:
                cn = o["colored_note"].strip()
                # Strip outer parens if redundant
                if cn.startswith("(") and cn.endswith(")") and cn.count("(") == 1:
                    cn = cn[1:-1].strip()
                opt_notes.append(cn)
            if opt_notes:
                notes.append(f"{t}: {' ; '.join(opt_notes)}")

            clean_opts.append({
                "text": t,
                "starred": o["starred"],
            })

        # Rejoin fragmented multi-line notes (e.g. closing paren on next line)
        merged_notes = []
        for n in notes:
            if merged_notes and (merged_notes[-1].count("(") > merged_notes[-1].count(")") or n[0].islower()):
                merged_notes[-1] = merged_notes[-1] + " " + n
            else:
                merged_notes.append(n)

        sec_counters[sec] += 1
        prefix = sec.upper()
        cid = f"{prefix}-{sec_counters[sec]:03d}"

        starred_indices = [i for i, o in enumerate(clean_opts) if o["starred"]]
        source_tags = extract_source_tags(stem)

        fixed_qs.append({
            "id": cid,
            "section": sec,
            "orig_num": onum,
            "page": q["page"],
            "source_tags": source_tags,
            "green_tag": q["green_tag"],
            "stem": stem,
            "options": [o["text"] for o in clean_opts],
            "pdf_starred_indices": starred_indices,
            "pdf_notes": merged_notes,
        })

    out_path = SCRATCH_DIR / "cleaned_mcqs.json"
    out_path.write_text(json.dumps(fixed_qs, ensure_ascii=False, indent=2), encoding="utf-8")

    # Quick QA verification on cleaned_mcqs.json
    print(f"Cleaned total: {len(fixed_qs)} (Ear={sec_counters['Ear']}, Nose={sec_counters['Nose']}, Throat={sec_counters['Throat']})")
    bad_opts = [q["id"] for q in fixed_qs if len(q["options"]) < 2 or any(not o.strip() for o in q["options"])]
    bad_stems = [q["id"] for q in fixed_qs if len(q["stem"]) < 10]
    bad_stars = [(q["id"], q["pdf_starred_indices"]) for q in fixed_qs if len(q["pdf_starred_indices"]) != 1]
    dup_opts = []
    for q in fixed_qs:
        norms = [o.lower().strip(" .") for o in q["options"]]
        if len(norms) != len(set(norms)):
            dup_opts.append(q["id"])
    print("  bad_opts:", bad_opts)
    print("  bad_stems:", bad_stems)
    print("  non-1-star:", bad_stars)
    print("  dup_opts:", dup_opts)

    # Split into 12 batches (~120 questions each) for parallel medical verification
    batch_dir = SCRATCH_DIR / "batches"
    batch_dir.mkdir(exist_ok=True)
    batch_size = 120
    num_batches = (len(fixed_qs) + batch_size - 1) // batch_size
    for b in range(num_batches):
        chunk = fixed_qs[b * batch_size : (b + 1) * batch_size]
        bp = batch_dir / f"batch_{b+1:02d}.json"
        bp.write_text(json.dumps(chunk, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"  batch_{b+1:02d}: {len(chunk)} Qs ({chunk[0]['id']} .. {chunk[-1]['id']})")


if __name__ == "__main__":
    clean_all()
