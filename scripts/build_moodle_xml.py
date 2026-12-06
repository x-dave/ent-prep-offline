import html
import json
import re
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
SCRATCH = REPO_ROOT / "scripts" / "work"
OUT_DIR = REPO_ROOT / "dataset"
OUT_DIR.mkdir(parents=True, exist_ok=True)

ORDER_DEP_PAT = re.compile(
    r"\b(all\s+(of\s+)?(the\s+)?(above|them)|none?\s+of\s+(the\s+)?(above|them)|both\s+[a-e]\s*(&|and)\s*[a-e])\b"
    r"|^[a-e]\s*(,|&|and)\s*[a-e]\b",
    re.I,
)

# Manual post-audit consistency override(s)
MANUAL_OVERRIDES = {
    "NOSE-085": {
        "correct_indices": [1],
        "changed": True,
        "explanation": (
            "Immediately upon removal of nasal packing on postoperative day 3 after submucous resection (SMR), "
            "reactive postoperative mucosal edema is by far the most common and expected cause of persistent bilateral "
            "nasal obstruction. The original PDF key (septal hematoma) is suboptimal in the absence of examination findings "
            "(bilateral smooth, fluctuant septal swellings) and because bilateral packing compresses the flaps until removal "
            "(aligned consistently with duplicate items NOSE-260 and NOSE-277)."
        ),
    }
}


def cdata(text: str) -> str:
    """Wrap text safely in CDATA, splitting any literal ']]>' sequence."""
    safe = text.replace("]]>", "]]]]><![CDATA[>")
    return f"<![CDATA[{safe}]]>"


def xml_escape_text(text: str) -> str:
    return html.escape(text, quote=False)


def clean_html_p(text: str) -> str:
    return f"<p>{html.escape(text, quote=False)}</p>"


def make_short_title(qid: str, orig_num: str, source_tags: list, stem: str) -> str:
    # Remove trailing source tags from snippet
    s = re.sub(r"\s*\((?:HBS|IMDC|RIHS|FMDC|YMDC)(?:\s*/\s*(?:HBS|IMDC|RIHS|FMDC|YMDC))*\)\s*$", "", stem).strip()
    snippet = s[:70].rstrip(" ,;:-")
    if len(s) > 70:
        snippet += "..."
    src = f" [{'/'.join(source_tags)}]" if source_tags else ""
    orig = f" (PDF #{orig_num})" if not orig_num.startswith("UNNUM") else " (PDF Unnumbered)"
    return f"{qid}{orig}{src} — {snippet}"


def parse_option_fix(ofix: str):
    m = re.match(r"^\s*(\d+)\s*:\s*(.+)$", ofix.strip())
    if not m:
        return None, None
    return int(m.group(1)), m.group(2).strip()


def build_all():
    cleaned = json.loads((SCRATCH / "cleaned_mcqs.json").read_text(encoding="utf-8"))
    vmap = {}
    for vf in sorted((SCRATCH / "verified").glob("batch_*_verified.json")):
        for r in json.loads(vf.read_text(encoding="utf-8"))["results"]:
            vmap[r["id"]] = r

    assert len(cleaned) == len(vmap) == 1434, f"Count mismatch: {len(cleaned)} vs {len(vmap)}"

    final_records = []
    corrections_by_sec = {"Ear": [], "Nose": [], "Throat": []}
    stem_fix_log = []
    opt_fix_log = []

    for q in cleaned:
        qid = q["id"]
        r = dict(vmap[qid])
        if qid in MANUAL_OVERRIDES:
            r.update(MANUAL_OVERRIDES[qid])

        stem = q["stem"]
        orig_stem = stem
        options = list(q["options"])
        orig_options = list(options)

        # Clean stray '~' in EAR-004 opt[0]
        if qid == "EAR-004" and options[0].endswith("~"):
            options[0] = options[0].rstrip("~ ").strip()

        # Apply verified stem_fix
        stem_fix = r.get("stem_fix", "").strip()
        if stem_fix:
            # Preserve source tags at end if original stem had them and stem_fix dropped them
            if q["source_tags"] and not re.search(r"\((?:HBS|IMDC|RIHS|FMDC|YMDC)", stem_fix):
                stem_fix = f"{stem_fix} ({'/'.join(q['source_tags'])})"
            stem = stem_fix
            stem_fix_log.append((qid, q["section"], q["orig_num"], orig_stem, stem))

        # Apply verified option_fix
        opt_fix_raw = r.get("option_fix", "").strip()
        opt_fix_note = ""
        if opt_fix_raw:
            fidx, ftext = parse_option_fix(opt_fix_raw)
            if fidx is not None and 0 <= fidx < len(options):
                old_opt = options[fidx]
                options[fidx] = ftext
                opt_fix_note = f"Option {chr(65 + fidx)} corrected from source typo '{old_opt}' to '{ftext}'."
                opt_fix_log.append((qid, q["section"], q["orig_num"], fidx, old_opt, ftext))

        correct_indices = sorted(set(r["correct_indices"]))
        pdf_indices = sorted(set(q["pdf_starred_indices"]))
        changed = correct_indices != pdf_indices
        explanation = r["explanation"].strip()

        # Build rich generalfeedback HTML paragraphs
        fb_paras = [f"<p><strong>Explanation:</strong> {html.escape(explanation, quote=False)}</p>"]

        if changed:
            pdf_labels = (
                ", ".join(f"{chr(65 + i)}. {orig_options[i]}" for i in pdf_indices if i < len(orig_options))
                if pdf_indices
                else "None (unmarked in source PDF)"
            )
            new_labels = ", ".join(f"{chr(65 + i)}. {options[i]}" for i in correct_indices)
            fb_paras.append(
                f"<p><strong>[Key Corrected]</strong> Verified answer: <em>{html.escape(new_labels, quote=False)}</em>. "
                f"Original PDF key was: <em>{html.escape(pdf_labels, quote=False)}</em>.</p>"
            )
            corrections_by_sec[q["section"]].append({
                "id": qid,
                "orig_num": q["orig_num"],
                "page": q["page"],
                "stem": stem,
                "pdf_labels": pdf_labels,
                "new_labels": new_labels,
                "explanation": explanation,
            })

        source_edit_notes = []
        if stem_fix:
            source_edit_notes.append(f"Stem text clarified from source PDF ('{orig_stem}').")
        if opt_fix_note:
            source_edit_notes.append(opt_fix_note)
        for pn in q["pdf_notes"]:
            if pn.startswith("Note: Source PDF"):
                source_edit_notes.append(pn)
        if source_edit_notes:
            fb_paras.append(
                f"<p><strong>[Source Edit Note]</strong> {html.escape(' '.join(source_edit_notes), quote=False)}</p>"
            )

        # Determine shuffleanswers
        order_dep = any(ORDER_DEP_PAT.search(opt) for opt in options)
        shuffle = not order_dep

        # Build tags
        tags = [q["section"]]
        for st in q["source_tags"]:
            if st not in tags:
                tags.append(st)
        if changed:
            tags.append("Key Corrected")
        if len(correct_indices) > 1:
            tags.append("Multi-Select")

        final_records.append({
            "id": qid,
            "section": q["section"],
            "orig_num": q["orig_num"],
            "page": q["page"],
            "source_tags": q["source_tags"],
            "title": make_short_title(qid, q["orig_num"], q["source_tags"], stem),
            "stem": stem,
            "options": options,
            "correct_indices": correct_indices,
            "pdf_starred_indices": pdf_indices,
            "key_corrected": changed,
            "single": len(correct_indices) == 1,
            "shuffleanswers": shuffle,
            "explanation": explanation,
            "generalfeedback_html": "\n".join(fb_paras),
            "tags": tags,
        })

    # Write verified JSON dataset
    json_out = OUT_DIR / "ent_mcqs_verified.json"
    json_out.write_text(json.dumps(final_records, ensure_ascii=False, indent=2), encoding="utf-8")

    # Build Moodle XML
    xml_lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        "<quiz>",
    ]

    sections_order = [
        ("Ear", "Ear ENT MCQs (Q1–Q434 including unnumbered items and OR variants; medically verified)"),
        ("Nose", "Nose &amp; Paranasal Sinuses ENT MCQs (Q1–Q323, Q435–Q492 including OR variants; medically verified)"),
        ("Throat", "Throat, Larynx, Oral Cavity &amp; Neck ENT MCQs (Q1–Q614 including unnumbered item; medically verified)"),
    ]

    for sec_name, sec_desc in sections_order:
        sec_qs = [rec for rec in final_records if rec["section"] == sec_name]
        xml_lines.append("")
        xml_lines.append(f"  <!-- Category: ENT MCQs / {sec_name} ({len(sec_qs)} questions) -->")
        xml_lines.append('  <question type="category">')
        xml_lines.append("    <category>")
        xml_lines.append(f"      <text>$course$/top/ENT MCQs/{sec_name}</text>")
        xml_lines.append("    </category>")
        xml_lines.append('    <info format="html">')
        xml_lines.append(f"      <text>{cdata(f'<p>{sec_desc}</p>')}</text>")
        xml_lines.append("    </info>")
        xml_lines.append("    <idnumber></idnumber>")
        xml_lines.append("  </question>")

        for rec in sec_qs:
            single_str = "true" if rec["single"] else "false"
            shuffle_str = "true" if rec["shuffleanswers"] else "false"
            xml_lines.append("")
            xml_lines.append('  <question type="multichoice">')
            xml_lines.append("    <name>")
            xml_lines.append(f"      <text>{xml_escape_text(rec['title'])}</text>")
            xml_lines.append("    </name>")
            xml_lines.append('    <questiontext format="html">')
            xml_lines.append(f"      <text>{cdata(clean_html_p(rec['stem']))}</text>")
            xml_lines.append("    </questiontext>")
            xml_lines.append('    <generalfeedback format="html">')
            xml_lines.append(f"      <text>{cdata(rec['generalfeedback_html'])}</text>")
            xml_lines.append("    </generalfeedback>")
            xml_lines.append("    <defaultgrade>1.0000000</defaultgrade>")
            xml_lines.append("    <penalty>0.3333333</penalty>")
            xml_lines.append("    <hidden>0</hidden>")
            xml_lines.append(f"    <idnumber>{xml_escape_text(rec['id'])}</idnumber>")
            xml_lines.append(f"    <single>{single_str}</single>")
            xml_lines.append(f"    <shuffleanswers>{shuffle_str}</shuffleanswers>")
            xml_lines.append("    <answernumbering>abc</answernumbering>")
            xml_lines.append("    <showstandardinstruction>0</showstandardinstruction>")
            xml_lines.append('    <correctfeedback format="html">')
            xml_lines.append(f"      <text>{cdata('<p>Your answer is correct.</p>')}</text>")
            xml_lines.append("    </correctfeedback>")
            xml_lines.append('    <partiallycorrectfeedback format="html">')
            xml_lines.append(f"      <text>{cdata('<p>Your answer is partially correct.</p>')}</text>")
            xml_lines.append("    </partiallycorrectfeedback>")
            xml_lines.append('    <incorrectfeedback format="html">')
            xml_lines.append(f"      <text>{cdata('<p>Your answer is incorrect.</p>')}</text>")
            xml_lines.append("    </incorrectfeedback>")
            xml_lines.append("    <shownumcorrect/>")

            # Compute Moodle-valid fractions
            k = len(rec["correct_indices"])
            if k == 1:
                pos_frac = "100"
                neg_frac = "0"
            elif k == 3:
                pos_frac = "33.33333"
                neg_frac = "-33.33333"
            else:
                pos_frac = f"{100.0 / k:.5f}"
                neg_frac = f"{-100.0 / k:.5f}"

            for oi, opt_text in enumerate(rec["options"]):
                is_corr = oi in rec["correct_indices"]
                frac = pos_frac if is_corr else neg_frac
                xml_lines.append(f'    <answer fraction="{frac}" format="html">')
                xml_lines.append(f"      <text>{cdata(clean_html_p(opt_text))}</text>")
                xml_lines.append('      <feedback format="html">')
                xml_lines.append("        <text></text>")
                xml_lines.append("      </feedback>")
                xml_lines.append("    </answer>")

            xml_lines.append("    <tags>")
            for t in rec["tags"]:
                xml_lines.append(f"      <tag><text>{xml_escape_text(t)}</text></tag>")
            xml_lines.append("    </tags>")
            xml_lines.append("  </question>")

    xml_lines.append("")
    xml_lines.append("</quiz>")
    xml_out = OUT_DIR / "ent_mcqs_moodle_pool.xml"
    xml_out.write_text("\n".join(xml_lines) + "\n", encoding="utf-8")

    # Build Markdown corrections & audit report
    total_corr = sum(len(v) for v in corrections_by_sec.values())
    rep = [
        "# ENT MCQ Pool — Medical Verification & Corrections Report",
        "",
        "## Summary",
        "",
        f"- **Total MCQs in Moodle XML Pool:** {len(final_records)}",
        f"  - **Ear:** {sum(1 for r in final_records if r['section'] == 'Ear')} questions ({len(corrections_by_sec['Ear'])} key corrections)",
        f"  - **Nose:** {sum(1 for r in final_records if r['section'] == 'Nose')} questions ({len(corrections_by_sec['Nose'])} key corrections)",
        f"  - **Throat:** {sum(1 for r in final_records if r['section'] == 'Throat')} questions ({len(corrections_by_sec['Throat'])} key corrections)",
        f"- **Total Answer Key Corrections:** {total_corr}",
        f"- **Source Stem Clarifications / Typo Fixes:** {len(stem_fix_log)}",
        f"- **Source Option Typo Fixes:** {len(opt_fix_log)}",
        "- **Boundary Page Overlaps Removed:** 2 (Ear p.71 / Nose p.1 overlap; Nose p.61 / Throat p.1 overlap)",
        "- **Source-Truncated Items Restored:** 3 (`NOSE-376` / PDF Nose #486, `THROAT-361`, `THROAT-363`)",
        "- **Order-Dependent Questions (`shuffleanswers=false`):** "
        f"{sum(1 for r in final_records if not r['shuffleanswers'])}",
        "",
    ]

    for sec in ("Ear", "Nose", "Throat"):
        items = corrections_by_sec[sec]
        rep.append(f"## {sec} — Corrected Answer Keys ({len(items)})")
        rep.append("")
        rep.append("| ID | PDF # | Original PDF Key | Verified Correct Answer | Clinical Rationale |")
        rep.append("| --- | --- | --- | --- | --- |")
        for it in items:
            rationale = it["explanation"].replace("|", "\\|").replace("\n", " ")
            pdf_l = it["pdf_labels"].replace("|", "\\|")
            new_l = it["new_labels"].replace("|", "\\|")
            rep.append(f"| `{it['id']}` | #{it['orig_num']} (p.{it['page']}) | {pdf_l} | **{new_l}** | {rationale} |")
        rep.append("")

    rep.append(f"## Source Stem Clarifications & Typo Fixes ({len(stem_fix_log)})")
    rep.append("")
    rep.append("| ID | PDF # | Original Stem | Corrected Stem |")
    rep.append("| --- | --- | --- | --- |")
    for qid, sec, onum, old_s, new_s in stem_fix_log:
        rep.append(f"| `{qid}` | {sec} #{onum} | {old_s.replace('|', '/')} | {new_s.replace('|', '/')} |")
    rep.append("")

    rep.append(f"## Source Option Typo Fixes ({len(opt_fix_log)})")
    rep.append("")
    rep.append("| ID | PDF # | Option | Original Text | Corrected Text |")
    rep.append("| --- | --- | --- | --- | --- |")
    for qid, sec, onum, fidx, old_o, new_o in opt_fix_log:
        rep.append(f"| `{qid}` | {sec} #{onum} | {chr(65 + fidx)} | {old_o.replace('|', '/')} | {new_o.replace('|', '/')} |")
    rep.append("")

    rep_out = OUT_DIR / "corrections_report.md"
    rep_out.write_text("\n".join(rep), encoding="utf-8")

    print(f"Generated Moodle XML: {xml_out} ({xml_out.stat().st_size:,} bytes)")
    print(f"Generated Verified JSON: {json_out} ({json_out.stat().st_size:,} bytes)")
    print(f"Generated Report: {rep_out} ({rep_out.stat().st_size:,} bytes)")
    print(f"Total MCQs: {len(final_records)} | Key Corrections: {total_corr} (Ear={len(corrections_by_sec['Ear'])}, Nose={len(corrections_by_sec['Nose'])}, Throat={len(corrections_by_sec['Throat'])})")
    print(f"Stem fixes: {len(stem_fix_log)} | Option fixes: {len(opt_fix_log)}")


if __name__ == "__main__":
    build_all()
