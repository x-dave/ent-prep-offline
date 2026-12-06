import json
import re
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
SCRATCH_DIR = REPO_ROOT / "scripts" / "work"

BLACK_COLORS = {(0.0, 0.0, 0.0), (0.125, 0.129, 0.141)}
HEADER_RED = (0.753, 0.0, 0.0)
NOTE_COLORS = {
    (0.753, 0.314, 0.302),  # maroon student note
    (0.0, 0.69, 0.941),     # blue reviewer note
    (0.573, 0.816, 0.314),  # green tag
    (0.608, 0.733, 0.349),  # green tag
}


def is_black(col):
    return tuple(col) in BLACK_COLORS


def is_note_color(col):
    return tuple(col) in NOTE_COLORS


def build_visual_lines(pages):
    """Group runs on each page into visual lines preserving run-level styling."""
    lines = []
    for pg in pages:
        pnum = pg["page"]
        cur_line = None
        for para in pg["paragraphs"]:
            for r in para["runs"]:
                y = r["y"]
                x = r["x"]
                # Start new line if y differs significantly (> 5.0 pt; superscripts are ~3-4 pt)
                if cur_line is None or abs(y - cur_line["y"]) > 5.0 or (x < cur_line["last_x"] - 20):
                    if cur_line is not None:
                        lines.append(cur_line)
                    cur_line = {
                        "page": pnum,
                        "y": y,
                        "x": x,
                        "last_x": x,
                        "runs": [r],
                    }
                else:
                    cur_line["runs"].append(r)
                    cur_line["last_x"] = max(cur_line["last_x"], x)
        if cur_line is not None:
            lines.append(cur_line)
    return lines


def line_text(line):
    return "".join(r["text"] for r in line["runs"])


def line_starts_with_bullet(line):
    for r in line["runs"]:
        t = r["text"]
        if not t:
            continue
        if "\uf0b7" in t or (r["symbol"] and t.strip()):
            return True
        if t.strip():
            return False
    return False


def line_non_bullet_bold_ratio(line):
    bold_chars = 0
    total_chars = 0
    for r in line["runs"]:
        t = r["text"].replace("\uf0b7", "").strip()
        if not t:
            continue
        if r["symbol"]:
            continue
        # ignore colored note runs for bold check
        if is_note_color(r["color"]):
            continue
        total_chars += len(t)
        if r["bold"]:
            bold_chars += len(t)
    if total_chars == 0:
        return 0.0
    return bold_chars / total_chars


def line_is_pure_colored_note(line):
    has_text = False
    for r in line["runs"]:
        t = r["text"].replace("\uf0b7", "").strip()
        if not t:
            continue
        has_text = True
        if not is_note_color(r["color"]):
            return False
    return has_text


def clean_spaces(s):
    s = s.replace("\uf0b7", "")
    s = re.sub(r"[ \t]+", " ", s)
    return s.strip()


def split_runs_black_vs_note(runs):
    """Separate main black text from colored note runs inside a line or option."""
    black_parts = []
    note_parts = []
    green_tags = []
    for r in runs:
        t = r["text"].replace("\uf0b7", "")
        if not t:
            continue
        col = tuple(r["color"])
        if col in ((0.573, 0.816, 0.314), (0.608, 0.733, 0.349)):
            green_tags.append(t)
        elif col in ((0.753, 0.314, 0.302), (0.0, 0.69, 0.941)):
            note_parts.append(t)
        else:
            black_parts.append(t)
    return clean_spaces("".join(black_parts)), clean_spaces("".join(note_parts)), clean_spaces("".join(green_tags))


def slice_section_lines(pdf_key, start_header, stop_header=None):
    pages = json.loads((SCRATCH_DIR / f"{pdf_key}_extracted.json").read_text(encoding="utf-8"))
    lines = build_visual_lines(pages)
    started = False
    out = []
    for ln in lines:
        txt = clean_spaces(line_text(ln))
        if not txt:
            continue
        is_red_header = any(tuple(r["color"]) == HEADER_RED for r in ln["runs"] if r["text"].strip())
        if not started:
            if is_red_header and txt.upper().startswith(start_header):
                started = True
            continue
        if stop_header and is_red_header and txt.upper().startswith(stop_header):
            break
        out.append(ln)
    return out


def parse_section(section_name, lines):
    """Parse visual lines of a section into raw question records."""
    questions = []
    cur_q = None
    cur_opt = None  # dict with runs list
    pending_or = False
    or_events = []

    def finish_opt():
        nonlocal cur_opt
        if cur_opt is not None and cur_q is not None:
            black, note, gtag = split_runs_black_vs_note(cur_opt["runs"])
            # Also check if asterisk was accidentally colored
            full = clean_spaces("".join(r["text"] for r in cur_opt["runs"]))
            has_star = "*" in black or ("*" in note and "*" not in black and re.search(r"\*\s*$", black + " " + note))
            # Check raw runs for star right after black text or inside black
            # More reliable: check if '*' appears in full before note or anywhere outside parentheses
            cur_q["options"].append({
                "raw_full": full,
                "black": black,
                "colored_note": note,
                "page": cur_opt["page"],
            })
            cur_opt = None

    def start_new_q(num_str, runs, page, unnumbered=False):
        nonlocal cur_q, cur_opt, pending_or
        finish_opt()
        q = {
            "section": section_name,
            "orig_num": num_str,
            "unnumbered": unnumbered,
            "page": page,
            "stem_runs": list(runs),
            "options": [],
            "notes": [],
            "green_tags": [],
            "preceded_by_or": pending_or,
        }
        pending_or = False
        questions.append(q)
        cur_q = q

    for idx, ln in enumerate(lines):
        txt = clean_spaces(line_text(ln))
        if not txt:
            continue

        bullet = line_starts_with_bullet(ln)
        bold_ratio = line_non_bullet_bold_ratio(ln)
        pure_note = line_is_pure_colored_note(ln)

        # Check standalone OR
        if not bullet and txt == "OR" and bold_ratio > 0.5:
            finish_opt()
            pending_or = True
            or_events.append((ln["page"], cur_q["orig_num"] if cur_q else None, len(cur_q["options"]) if cur_q else 0))
            continue

        # Check standalone Note: / Hint: / Mnemonic: lines (black or colored)
        if not bullet and (pure_note or re.match(r"^(Note\s*:|Hint\s*:|Mnemonic\s*:|Because\b|\(Dhingra=|\(cryoprobe\b|\(OME-|\(Fistula\b|\(Normal\b|\(The\b|\(From\b|\(Sinus\b|\(Forehead\b|\(Presbycusis\)|\bStapedial reflex\b|\bSpeech frequency\b|\bGradenigo’s syndrome=|\bThe abscess may\b|\band angle of jaw\b|\bparapharyngeal space\b|\(Kernig|\(concave\b|\(Begins\b|\(epitympanum\b|\(Histologic\b|\(All are\b)", txt)):
            if cur_opt is not None and not pure_note and not re.match(r"^(Note\s*:|Hint\s*:|Mnemonic\s*:)", txt):
                # Might be continuation of option? Check x indent or previous option
                pass
            if cur_q is not None:
                # If cur_opt is open and this is pure colored note continuing an option's colored note
                if cur_opt is not None and pure_note:
                    # Wait: check if the previous line in cur_opt ended with an unclosed '('
                    prev_full = "".join(r["text"] for r in cur_opt["runs"])
                    if prev_full.count("(") > prev_full.count(")"):
                        cur_opt["runs"].append({"text": " ", "bold": False, "symbol": False, "color": ln["runs"][0]["color"], "x": ln["x"], "y": ln["y"]})
                        cur_opt["runs"].extend(ln["runs"])
                        continue
                finish_opt()
                cur_q["notes"].append(txt)
            continue

        # Check numbered question start: bold line starting with digits + '.' (and not bullet)
        m_num = re.match(r"^(\d+)\.\s*(.*)$", txt)
        if not bullet and m_num and bold_ratio >= 0.5:
            qnum = m_num.group(1)
            # Strip leading number from runs? Keep full runs and strip later
            start_new_q(qnum, ln["runs"], ln["page"], unnumbered=False)
            continue

        # Check unnumbered bold question (no bullet, bold_ratio >= 0.7, not continuing current stem when options already exist!)
        if not bullet and bold_ratio >= 0.7:
            if cur_q is not None and len(cur_q["options"]) == 0 and not pending_or:
                # Continuation of current question stem!
                cur_q["stem_runs"].append({"text": " ", "bold": True, "symbol": False, "color": [0.0, 0.0, 0.0], "x": ln["x"], "y": ln["y"]})
                cur_q["stem_runs"].extend(ln["runs"])
                continue
            else:
                # New unnumbered question (like Ear p.63 "The following is true regarding the Eustachian tube. (RIHS)")
                start_new_q(f"UNNUM_p{ln['page']}", ln["runs"], ln["page"], unnumbered=True)
                continue

        # Check bulleted bold line! (Either unnumbered question or bold stem continuation like Nose 103 / Throat 118)
        if bullet and bold_ratio >= 0.7:
            # Distinguish stem continuation vs brand new unnumbered question
            if cur_q is not None and len(cur_q["options"]) == 0 and len(txt) < 40:
                # e.g., "• What is diagnosis?" or "• Which one is that?"
                cur_q["stem_runs"].append({"text": " ", "bold": True, "symbol": False, "color": [0.0, 0.0, 0.0], "x": ln["x"], "y": ln["y"]})
                cur_q["stem_runs"].extend(ln["runs"])
                continue
            else:
                # Unnumbered question accidentally bulleted! (e.g., Ear p.10 "A 65-year-old...", Throat p.92 "The most common site...")
                start_new_q(f"UNNUM_p{ln['page']}", ln["runs"], ln["page"], unnumbered=True)
                continue

        # Check regular bullet option
        if bullet:
            # Special case: pending_or right after options (Pattern B: same stem, second option set — Ear 90, Nose 33!)
            if pending_or and cur_q is not None and len(cur_q["options"]) > 0:
                # Duplicate previous question's stem as a new variant question!
                prev_stem = list(cur_q["stem_runs"])
                prev_num = cur_q["orig_num"]
                prev_page = cur_q["page"]
                cur_q["orig_num"] = f"{prev_num}a"
                start_new_q(f"{prev_num}b", prev_stem, ln["page"], unnumbered=False)
                cur_q["preceded_by_or"] = True
            finish_opt()
            cur_opt = {"page": ln["page"], "runs": list(ln["runs"])}
            continue

        # Non-bullet, non-bold continuation line!
        if cur_opt is not None:
            # Check if this is a standalone black note line after options (e.g., Hint: GASS or (note...))
            cur_opt["runs"].append({"text": " ", "bold": False, "symbol": False, "color": ln["runs"][0]["color"], "x": ln["x"], "y": ln["y"]})
            cur_opt["runs"].extend(ln["runs"])
        elif cur_q is not None and len(cur_q["options"]) == 0:
            # Continuation of stem (maybe non-bold note inside stem)
            cur_q["stem_runs"].append({"text": " ", "bold": False, "symbol": False, "color": ln["runs"][0]["color"], "x": ln["x"], "y": ln["y"]})
            cur_q["stem_runs"].extend(ln["runs"])
        elif cur_q is not None:
            cur_q["notes"].append(txt)

    finish_opt()

    # Post-process: handle Pattern A OR (question with 0 options followed by OR and next question with options)
    # Walk backwards so chains like Nose 20 OR 21 OR 22 all inherit options from 22!
    for i in range(len(questions) - 2, -1, -1):
        if len(questions[i]["options"]) == 0 and questions[i + 1]["preceded_by_or"] and len(questions[i + 1]["options"]) > 0:
            questions[i]["options"] = [dict(o) for o in questions[i + 1]["options"]]
            questions[i]["inherited_options_from"] = questions[i + 1]["orig_num"]

    # Clean stems and extract stars
    cleaned = []
    for q in questions:
        stem_black, stem_note, stem_green = split_runs_black_vs_note(q["stem_runs"])
        # Remove leading "123." from stem_black
        stem_clean = re.sub(r"^\d+\.\s*", "", stem_black).strip()
        notes = list(q["notes"])
        if stem_note:
            notes.insert(0, stem_note)
        # Process options
        opts = []
        starred_indices = []
        for oi, o in enumerate(q["options"]):
            b = o["black"]
            cn = o["colored_note"]
            raw = o["raw_full"]
            has_star = ("*" in b) or ("*" in raw)
            if has_star:
                starred_indices.append(oi)
            # Strip '*' from display text
            b_clean = re.sub(r"\s*\*\s*", " ", b).strip()
            b_clean = re.sub(r"\s+", " ", b_clean)
            # Remove accidental leading "b. " / "c. " / "d. " / "e. " / "h. " prefixes? Keep raw for audit first!
            opts.append({
                "text": b_clean,
                "colored_note": cn,
                "raw_full": raw,
                "starred": has_star,
            })

        cleaned.append({
            "section": section_name,
            "orig_num": q["orig_num"],
            "unnumbered": q["unnumbered"],
            "page": q["page"],
            "stem": stem_clean,
            "green_tag": stem_green,
            "options": opts,
            "starred_indices": starred_indices,
            "notes": notes,
            "preceded_by_or": q["preceded_by_or"],
            "inherited_options_from": q.get("inherited_options_from"),
        })

    return cleaned, or_events


def main():
    ear_lines = slice_section_lines("ear_pdf", "EAR:", "NOSE:")
    nose_lines = slice_section_lines("nose_pdf", "NOSE:", "THROAT:")
    throat_lines = slice_section_lines("throat_pdf", "THROAT:", None)

    print(f"Visual lines: EAR={len(ear_lines)}, NOSE={len(nose_lines)}, THROAT={len(throat_lines)}")

    all_qs = []
    for sec, lines in [("Ear", ear_lines), ("Nose", nose_lines), ("Throat", throat_lines)]:
        qs, ors = parse_section(sec, lines)
        all_qs.extend(qs)
        print(f"\n=== {sec}: {len(qs)} questions | OR events: {ors} ===")
        unnum = [q for q in qs if q["unnumbered"]]
        print(f"  Unnumbered ({len(unnum)}): {[(q['orig_num'], q['stem'][:60]) for q in unnum]}")
        bad_stars = [q for q in qs if len(q["starred_indices"]) != 1]
        print(f"  Star count != 1 ({len(bad_stars)}): {[(q['orig_num'], q['page'], len(q['options']), q['starred_indices'], q['stem'][:50]) for q in bad_stars]}")
        bad_opt_cnt = [q for q in qs if len(q["options"]) < 4 or len(q["options"]) > 5]
        print(f"  Option count not 4-5 ({len(bad_opt_cnt)}): {[(q['orig_num'], q['page'], len(q['options']), q['stem'][:50]) for q in bad_opt_cnt]}")
        # Check number gaps / jumps
        nums = [int(re.match(r"^(\d+)", q["orig_num"]).group(1)) for q in qs if re.match(r"^\d+", q["orig_num"])]
        jumps = []
        for a, b in zip(nums, nums[1:]):
            if b != a + 1 and b != a:
                jumps.append((a, b))
        print(f"  Number jumps: {jumps}")
        inherited = [q for q in qs if q["inherited_options_from"]]
        print(f"  Inherited options ({len(inherited)}): {[(q['orig_num'], '<-', q['inherited_options_from']) for q in inherited]}")

    out_path = SCRATCH_DIR / "parsed_raw.json"
    out_path.write_text(json.dumps(all_qs, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"\nTotal parsed questions: {len(all_qs)} -> saved to {out_path}")


if __name__ == "__main__":
    main()
