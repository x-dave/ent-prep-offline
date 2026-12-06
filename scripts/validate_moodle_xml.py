import re
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
XML_PATH = REPO_ROOT / "dataset" / "ent_mcqs_moodle_pool.xml"

raw_text = XML_PATH.read_text(encoding="utf-8")

# 1. Check illegal XML 1.0 control chars
bad_ctrl = re.findall(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", raw_text)
assert not bad_ctrl, f"Found illegal XML 1.0 control chars: {len(bad_ctrl)}"

# 2. Strict XML parse
tree = ET.parse(XML_PATH)
root = tree.getroot()
assert root.tag == "quiz", f"Expected <quiz>, got <{root.tag}>"

VALID_MOODLE_FRACTIONS = {
    "100", "90", "83.33333", "80", "75", "70", "66.66667", "60", "50",
    "40", "33.33333", "30", "25", "20", "16.66667", "14.28571", "12.5",
    "11.11111", "10", "5", "0",
    "-5", "-10", "-11.11111", "-12.5", "-14.28571", "-16.66667", "-20",
    "-25", "-30", "-33.33333", "-40", "-50", "-60", "-66.66667", "-70",
    "-75", "-80", "-83.33333", "-90", "-100",
}

ORDER_DEP_PAT = re.compile(
    r"\b(all\s+(of\s+)?(the\s+)?(above|them)|none?\s+of\s+(the\s+)?(above|them)|both\s+[a-e]\s*(&|and)\s*[a-e])\b"
    r"|^[a-e]\s*(,|&|and)\s*[a-e]\b",
    re.I,
)

cur_cat = None
cat_counts = {}
seen_ids = set()
errors = []
corrected_tagged = 0
multi_select_cnt = 0
unshuffled_cnt = 0

for q in root.findall("question"):
    qtype = q.get("type")
    if qtype == "category":
        cur_cat = q.findtext("category/text", "").strip()
        cat_counts[cur_cat] = 0
        continue

    if qtype != "multichoice":
        errors.append(f"Unexpected question type: {qtype}")
        continue

    cat_counts[cur_cat] = cat_counts.get(cur_cat, 0) + 1
    qid = q.findtext("idnumber", "").strip()
    name = q.findtext("name/text", "").strip()
    qtext = q.findtext("questiontext/text", "").strip()
    gfb = q.findtext("generalfeedback/text", "").strip()
    single = q.findtext("single", "").strip()
    shuffle = q.findtext("shuffleanswers", "").strip()

    if not qid or qid in seen_ids:
        errors.append(f"Missing/duplicate idnumber: {qid}")
    seen_ids.add(qid)
    if not name:
        errors.append(f"{qid}: empty name")
    if not qtext:
        errors.append(f"{qid}: empty questiontext")
    if not gfb:
        errors.append(f"{qid}: empty generalfeedback")
    if "\uf0b7" in qtext or "\uf0b7" in gfb:
        errors.append(f"{qid}: stray bullet char in stem/feedback")

    answers = q.findall("answer")
    if len(answers) < 2:
        errors.append(f"{qid}: fewer than 2 answers ({len(answers)})")

    pos_sum = 0.0
    pos_cnt = 0
    opt_norms = set()
    has_order_dep = False
    for a in answers:
        frac_s = a.get("fraction", "")
        if frac_s not in VALID_MOODLE_FRACTIONS:
            errors.append(f"{qid}: non-standard Moodle fraction '{frac_s}'")
        fv = float(frac_s)
        if fv > 0:
            pos_sum += fv
            pos_cnt += 1
        atext = a.findtext("text", "").strip()
        # Strip <p>...</p> for content checks
        plain = re.sub(r"<[^>]+>", "", atext).strip()
        if not plain:
            errors.append(f"{qid}: empty answer option")
        if "*" in plain or "\uf0b7" in plain:
            errors.append(f"{qid}: stray '*' or bullet in answer: {plain!r}")
        norm = plain.lower().strip(" .")
        if norm in opt_norms:
            errors.append(f"{qid}: duplicate answer option: {plain!r}")
        opt_norms.add(norm)
        if ORDER_DEP_PAT.search(plain):
            has_order_dep = True

    if single == "true":
        if pos_cnt != 1 or abs(pos_sum - 100.0) > 0.001:
            errors.append(f"{qid}: single=true but pos_cnt={pos_cnt}, pos_sum={pos_sum}")
    elif single == "false":
        multi_select_cnt += 1
        if pos_cnt < 2 or abs(pos_sum - 100.0) > 0.01:
            errors.append(f"{qid}: single=false but pos_cnt={pos_cnt}, pos_sum={pos_sum}")
    else:
        errors.append(f"{qid}: invalid single value '{single}'")

    if has_order_dep and shuffle != "false":
        errors.append(f"{qid}: order-dependent option has shuffleanswers={shuffle}")
    if shuffle == "false":
        unshuffled_cnt += 1

    tags = [t.findtext("text", "").strip() for t in q.findall("tags/tag")]
    if "Key Corrected" in tags:
        corrected_tagged += 1
        if "[Key Corrected]" not in gfb:
            errors.append(f"{qid}: tagged Key Corrected but missing notice in generalfeedback")

print("XML WELL-FORMED: PASS")
print("Categories:", cat_counts)
print("Total multichoice questions:", sum(cat_counts.values()))
print("Multi-select questions:", multi_select_cnt)
print("Key Corrected tagged:", corrected_tagged)
print("Order-dependent (shuffleanswers=false):", unshuffled_cnt)
print("Validation errors:", len(errors))
for e in errors[:20]:
    print("  ERROR:", e)
assert len(errors) == 0, f"Validation failed with {len(errors)} errors!"
print("ALL MOODLE XML VALIDATION CHECKS PASSED 100%!")
