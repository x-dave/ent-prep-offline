"""Generate source ENT clinical study notes, past papers, and medical diagram PNGs.

Plaintext source assets live strictly in `study-materials/` and `pdfs/`.
The Python Admin Tool encrypts them per customer with unique AES-256-GCM keys
before packaging `.entpack` / `.entbundle` files for the Android app.
"""

import json
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

REPO_ROOT = Path(__file__).resolve().parent.parent
MATERIALS_DIR = REPO_ROOT / "study-materials"
DATASET_JSON = REPO_ROOT / "dataset" / "ent_mcqs_verified.json"


def _load_font(size: int, bold: bool = False):
    candidates = (
        ["C:/Windows/Fonts/segoeuib.ttf", "C:/Windows/Fonts/arialbd.ttf"]
        if bold
        else ["C:/Windows/Fonts/segoeui.ttf", "C:/Windows/Fonts/arial.ttf"]
    )
    for path in candidates:
        if Path(path).exists():
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def build_clinical_notes():
    notes = [
        {
            "note_id": "NOTE-EAR-01",
            "subject": "Ear",
            "chapter": "Facial Nerve & Otalgia",
            "title": "Facial Nerve Anatomy & Topodiagnostic Localization",
            "summary": "Intratemporal segments, branch order, Schirmer tear test, stapedial reflex, and chorda tympani taste localization.",
            "sections": [
                {
                    "heading": "Intratemporal Segments",
                    "body": "1. Meatal segment (within IAC) -> 2. Labyrinthine segment (narrowest bony canal ~0.68 mm; most vulnerable to ischemic compression, terminates at geniculate ganglion) -> 3. Tympanic / horizontal segment (runs superior to oval window) -> 4. Mastoid / vertical segment (longest intratemporal segment, exits via stylomastoid foramen)."
                },
                {
                    "heading": "Topodiagnostic Localization",
                    "body": "• Proximal to geniculate ganglion: decreased lacrimation (Schirmer test < 5 mm in 5 min via greater superficial petrosal nerve) + absent stapedial reflex + loss of anterior 2/3 tongue taste + LMN facial paralysis.\n• Between geniculate ganglion and nerve to stapedius: normal lacrimation, absent stapedial reflex (hyperacusis), altered taste.\n• Between nerve to stapedius and chorda tympani: normal lacrimation & reflex, loss of taste + decreased submandibular salivation.\n• Distal to stylomastoid foramen (e.g. Bell's palsy extratemporal): pure motor LMN palsy sparing lacrimation, stapedial reflex, and taste."
                },
                {
                    "heading": "Temporal Bone Fractures",
                    "body": "• Longitudinal fracture (~80%): parallel to petrous ridge, conductive hearing loss, TM perforation/hemotympanum, delayed incomplete facial palsy (~15-20%).\n• Transverse fracture (~20%): perpendicular to petrous ridge, profound SNHL & severe vertigo (otic capsule), immediate complete facial palsy (~50%)."
                }
            ]
        },
        {
            "note_id": "NOTE-EAR-02",
            "subject": "Ear",
            "chapter": "Inner Ear, Vestibular & Audiology",
            "title": "Tuning Fork Tests, Audiometry & Otosclerosis",
            "summary": "Rinne, Weber, Schwabach interpretation, false-negative Rinne, Carhart's notch, and Noise-Induced Hearing Loss.",
            "sections": [
                {
                    "heading": "Tuning Fork Essentials (512 Hz Standard)",
                    "body": "• Rinne Test: Air conduction > Bone conduction (Positive) is normal or SNHL. BC > AC (Negative) indicates conductive hearing loss > 15-20 dB. Beware false-negative Rinne in profound unilateral SNHL (transcranial bone transmission to healthy cochlea; Weber lateralizes to healthy ear).\n• Weber Test: Lateralizes to the WORSE ear in conductive loss, and to the BETTER ear in sensorineural loss.\n• Bing Test: Occlusion of EAC improves BC in normal/SNHL ears (Positive Bing), absent in conductive fixation (Negative Bing — otosclerosis)."
                },
                {
                    "heading": "Otosclerosis & Noise Dip",
                    "body": "• Otosclerosis classically presents in females 20-30 years old (worsening in pregnancy) with progressive bilateral conductive hearing loss, paracusis Willisii, Schwartze sign (pinkish promontory glow), and Carhart's notch at 2000 Hz on bone conduction.\n• Noise-Induced Hearing Loss (NIHL) produces a classic acoustic dip centered around 4000 Hz (4000-6000 Hz) with recovery at 8000 Hz."
                }
            ]
        },
        {
            "note_id": "NOTE-EAR-03",
            "subject": "Ear",
            "chapter": "Chronic Otitis Media & Complications",
            "title": "Tubotympanic vs Atticoantral CSOM & Complications",
            "summary": "Safe vs unsafe CSOM differentiation, cholesteatoma bone erosion, lateral sinus thrombosis, Bezold abscess, and Gradenigo triad.",
            "sections": [
                {
                    "heading": "Safe vs Unsafe CSOM",
                    "body": "• Tubotympanic (Safe/Mucosal): Central pars tensa perforation, profuse mucoid/mucopurulent odorless discharge, rare intracranial complications.\n• Atticoantral (Unsafe/Squamosal): Attic (pars flaccida) or posterosuperior marginal perforation, scanty foul-smelling discharge, cholesteatoma pearls, granulation tissue, and osteitis of long process of incus (most commonly eroded ossicle)."
                },
                {
                    "heading": "High-Yield Named Complications",
                    "body": "• Lateral Semicircular Canal Fistula (~90% of labyrinthine fistulae): positive fistula test (vertigo & nystagmus on tragal pressure).\n• Lateral Sinus Thrombophlebitis: spiking picket-fence fever, Griesinger sign (postauricular edema over mastoid emissary vein), positive Tobey-Ayer / Crowe-Beck tests.\n• Bezold Abscess: pus tracks from mastoid tip into sternocleidomastoid fascial sheath.\n• Citelli Abscess: tracks along posterior belly of digastric.\n• Gradenigo Triad (Petrous Apicitis): retro-orbital deep pain (CN V), lateral rectus palsy (CN VI), persistent otorrhea."
                }
            ]
        },
        {
            "note_id": "NOTE-NOSE-01",
            "subject": "Nose",
            "chapter": "Epistaxis, Trauma & CSF Rhinorrhea",
            "title": "Epistaxis Anatomy, Little's Area & Escalation Protocol",
            "summary": "Kiesselbach's plexus arteries, Woodruff's posterior plexus, packing order, and arterial ligation hierarchy.",
            "sections": [
                {
                    "heading": "Vascular Supply & Sites",
                    "body": "• Kiesselbach's Plexus (Little's Area — anteroinferior septum, most common epistaxis site): 4 vessels converge — (1) Anterior ethmoidal artery (ICA branch), (2) Sphenopalatine artery (ECA/maxillary branch), (3) Greater palatine artery, (4) Septal branch of superior labial artery.\n• Woodruff's Plexus: posterior venous plexus beneath inferior meatus/sphenopalatine region causing posterior epistaxis in hypertensive elderly patients."
                },
                {
                    "heading": "Management Ladder",
                    "body": "1. Pinch soft ala of nose (Trotter method) + lean forward + cold compress.\n2. Identify bleeding point -> chemical cautery (silver nitrate / TCA) or bipolar electrocautery.\n3. Anterior nasal packing (Merocel or ribbon gauze lubricated with antibiotic ointment, 48 hours).\n4. Posterior nasal packing / Foley catheter balloon + prophylactic antibiotics (prevent toxic shock syndrome).\n5. Endoscopic Sphenopalatine Artery Ligation (ESPAL) -> Maxillary -> External Carotid -> Ethmoidal artery ligation."
                }
            ]
        },
        {
            "note_id": "NOTE-NOSE-02",
            "subject": "Nose",
            "chapter": "Nasal Polyps & Sinonasal Tumors",
            "title": "Antrochoanal vs Ethmoidal Polyps, JNA & Inverted Papilloma",
            "summary": "Clinical comparison, Samter triad, Holman-Miller sign, and Ringertz tumor recurrence.",
            "sections": [
                {
                    "heading": "Polyps Comparison",
                    "body": "• Antrochoanal Polyp: usually unilateral, single, originates in maxillary antrum, younger patients/children, dumbbell shape emerging posteriorly into choana, minimal eosinophilia; investigation of choice is Coronal CT PNS.\n• Ethmoidal Polyps: bilateral, multiple, grape-like pale insensate masses probing free all around, adults with allergy/Samter triad (aspirin sensitivity + asthma + nasal polyps), cystic fibrosis in children."
                },
                {
                    "heading": "Juvenile Nasopharyngeal Angiofibroma (JNA) vs Inverted Papilloma",
                    "body": "• JNA: adolescent males (10-20 yrs), profuse spontaneous epistaxis + nasal obstruction, reddish-blue nasopharyngeal mass from sphenopalatine foramen; Holman-Miller sign (anterior bowing of posterior maxillary wall on CT); biopsy CONTRAINDICATED; preoperative angiography + embolization then surgical excision.\n• Inverted Papilloma (Transitional Cell / Ringertz Tumor): older men (50-60 yrs), unilateral nasal mass invading maxillary antrum, local bone remodeling, high recurrence unless medial maxillectomy done, ~5-15% malignant transformation to SCC."
                }
            ]
        },
        {
            "note_id": "NOTE-THROAT-01",
            "subject": "Throat",
            "chapter": "Larynx, Voice & Airway Management",
            "title": "Stridor, Epiglottitis vs Croup & Vocal Cord Paralysis",
            "summary": "Acute pediatric airway emergencies, Semon's law, Wagner-Grossman theory, and emergency airway hierarchy.",
            "sections": [
                {
                    "heading": "Acute Epiglottitis vs Acute Laryngotracheobronchitis (Croup)",
                    "body": "• Epiglottitis (Haemophilus influenzae type b): rapid toxic onset, high fever, tripod posture, drooling, dysphagia, muffled hot-potato voice, Thumb Sign on lateral neck X-ray; DO NOT examine pharynx with tongue depressor — secure airway in OR + IV ceftriaxone.\n• Croup (Parainfluenza virus): gradual viral prodrome, barking seal-like cough, inspiratory stridor, Steeple Sign on AP neck X-ray; humidified O2, nebulized racemic epinephrine, dexamethasone."
                },
                {
                    "heading": "Vocal Cord Nerves & Palsies",
                    "body": "• Only abductor of vocal cords: Posterior Cricoarytenoid muscle (supplied by Recurrent Laryngeal Nerve).\n• Only tensor innervated externally by Superior Laryngeal Nerve (external branch): Cricothyroid muscle (damage causes weak, breathy/low-pitch voice, inability to sing high notes).\n• Bilateral RLN paralysis: cords lie in median/paramedian position -> severe inspiratory stridor requiring urgent airway/tracheostomy + later cordotomy."
                }
            ]
        },
        {
            "note_id": "NOTE-THROAT-02",
            "subject": "Throat",
            "chapter": "Pharynx, Tonsils & Adenoids",
            "title": "Deep Neck Space Infections & Peritonsillar Abscess",
            "summary": "Quinsy drainage landmark, parapharyngeal carotid sheath danger, retropharyngeal lymph nodes of Gillette, and Ludwig's angina.",
            "sections": [
                {
                    "heading": "Quinsy & Neck Spaces",
                    "body": "• Peritonsillar Abscess (Quinsy): unilateral severe odynophagia, trismus, hot-potato voice, uvula pushed to opposite side. I&D at point of maximal bulge just lateral to intersection of vertical line along anterior pillar and horizontal line across base of uvula.\n• Retropharyngeal Abscess (Acute): children < 4 yrs (suppuration of nodes of Gillette), neck stiffness, widening of prevertebral space on lateral X-ray; Chronic in adults -> caries spine / Pott's disease.\n• Ludwig's Angina: bilateral rapidly spreading cellulitis of submandibular + sublingual spaces from mandibular molar infection; woody floor of mouth pushing tongue superiorly/posteriorly -> airway compromise is leading cause of death."
                }
            ]
        },
    ]

    notes_dir = MATERIALS_DIR / "notes"
    notes_dir.mkdir(parents=True, exist_ok=True)
    out_path = notes_dir / "ent_clinical_notes.json"
    out_path.write_text(json.dumps(notes, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Generated {len(notes)} clinical notes -> {out_path}")


def build_past_papers():
    mcqs = json.loads(DATASET_JSON.read_text(encoding="utf-8"))
    by_tag = {}
    for q in mcqs:
        for tag in q.get("source_tags", []):
            by_tag.setdefault(tag, []).append(q)

    # Create structured Past Paper collections combining major exam tags and curated subject mocks
    papers = []
    specs = [
        ("PAPER-EAR-IMDC", "Ear", "IMDC Otology & Audiology Past Paper", "IMDC", [q for q in by_tag.get("IMDC", []) if q["section"] == "Ear"][:30]),
        ("PAPER-EAR-HBS", "Ear", "HBS Comprehensive Ear Past Questions", "HBS", [q for q in by_tag.get("HBS", []) if q["section"] == "Ear"][:30]),
        ("PAPER-NOSE-HBS", "Nose", "HBS Rhinology & Sinusitis Past Paper", "HBS", [q for q in by_tag.get("HBS", []) if q["section"] == "Nose"][:30]),
        ("PAPER-NOSE-IMDC", "Nose", "IMDC Nasal Polyps, Epistaxis & Trauma Set", "IMDC", [q for q in by_tag.get("IMDC", []) if q["section"] == "Nose"][:30]),
        ("PAPER-THROAT-HBS", "Throat", "HBS Larynx, Airway & Pharynx Past Paper", "HBS", [q for q in by_tag.get("HBS", []) if q["section"] == "Throat"][:35]),
        ("PAPER-THROAT-IMDC", "Throat", "IMDC Head, Neck & Throat Past Paper", "IMDC", [q for q in by_tag.get("IMDC", []) if q["section"] == "Throat"][:35]),
        ("PAPER-ENT-CORRECTED", "ALL", "High-Yield Corrected Key Verification Paper", "Audit-Verified", [q for q in mcqs if q.get("key_corrected")][:50]),
    ]

    for pid, subj, title, exam_tag, qlist in specs:
        if not qlist:
            continue
        items = []
        for idx, q in enumerate(qlist, start=1):
            letters = ", ".join(chr(ord("A") + ci) for ci in q["correct_indices"])
            items.append({
                "number": idx,
                "question_id": q["id"],
                "chapter": q.get("chapter", "General"),
                "stem": q["stem"],
                "options": q["options"],
                "correct_indices": q["correct_indices"],
                "answer_label": letters,
                "explanation": q["explanation"],
            })
        papers.append({
            "paper_id": pid,
            "subject": subj,
            "exam_tag": exam_tag,
            "title": title,
            "recommended_minutes": max(15, len(items)),
            "question_ids": [q["id"] for q in qlist],
            "items": items,
        })

    pp_dir = MATERIALS_DIR / "past_papers"
    pp_dir.mkdir(parents=True, exist_ok=True)
    out_path = pp_dir / "ent_past_papers.json"
    out_path.write_text(json.dumps(papers, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Generated {len(papers)} past papers ({sum(len(p['items']) for p in papers)} items) -> {out_path}")


def _new_diagram(title: str, subtitle: str, accent: tuple[int, int, int]):
    w, h = 1200, 860
    img = Image.new("RGB", (w, h), (247, 250, 252))
    draw = ImageDraw.Draw(img)
    # Header bar
    draw.rectangle([0, 0, w, 96], fill=accent)
    f_title = _load_font(30, bold=True)
    f_sub = _load_font(18, bold=False)
    draw.text((36, 18), title, fill=(255, 255, 255), font=f_title)
    draw.text((36, 58), subtitle, fill=(225, 248, 242), font=f_sub)
    # Footer watermark note
    f_small = _load_font(15, bold=False)
    draw.text((36, h - 32), "ENT Prep Offline DRM Vault • AES-256-GCM Protected Study Diagram", fill=(110, 125, 138), font=f_small)
    return img, draw


def build_diagrams():
    img_dir = MATERIALS_DIR / "images"
    img_dir.mkdir(parents=True, exist_ok=True)
    f_b = _load_font(20, bold=True)
    f_r = _load_font(17, bold=False)
    f_lg = _load_font(24, bold=True)

    # 1. Tympanic Membrane Quadrants (Ear)
    img, d = _new_diagram(
        "Tympanic Membrane Quadrants & Surgical Landmarks",
        "Right Tympanic Membrane (Otoscopy View) — Safe Myringotomy vs Posterosuperior Danger Zone",
        (11, 110, 91),
    )
    cx, cy, rad = 450, 460, 240
    d.ellipse([cx - rad, cy - rad, cx + rad, cy + rad], fill=(242, 224, 214), outline=(140, 74, 58), width=5)
    # Quadrant cross along handle of malleus angle
    d.line([cx, cy - rad + 8, cx, cy + rad - 8], fill=(100, 110, 120), width=3)
    d.line([cx - rad + 8, cy, cx + rad - 8, cy], fill=(100, 110, 120), width=3)
    # Handle of malleus
    d.line([cx - 28, cy - 170, cx, cy], fill=(255, 248, 230), width=14)
    d.line([cx - 28, cy - 170, cx, cy], fill=(170, 130, 80), width=3)
    # Cone of light (anteroinferior)
    d.polygon([(cx, cy), (cx + 125, cy + 160), (cx + 165, cy + 125)], fill=(255, 250, 185), outline=(215, 185, 65))
    # Myringotomy arc (posteroinferior)
    d.arc([cx - 175, cy + 25, cx - 35, cy + 175], start=110, end=205, fill=(14, 130, 70), width=8)
    # Legend cards on right
    cards = [
        ("Posterosuperior (DANGER)", (190, 45, 45), "Incus, Stapes & Chorda Tympani.\nAVOID myringotomy here."),
        ("Anterosuperior", (45, 95, 165), "Lateral process of malleus.\nEustachian tube orifice region."),
        ("Posteroinferior (SAFE)", (14, 130, 70), "Preferred J-shaped myringotomy\nsite for ASOM drainage."),
        ("Anteroinferior", (180, 120, 15), "Cone of light reflection.\nPreferred grommet placement in OME."),
    ]
    y = 150
    for title, col, desc in cards:
        d.rounded_rectangle([740, y, 1150, y + 130], radius=14, fill=(255, 255, 255), outline=col, width=3)
        d.text((760, y + 14), title, fill=col, font=f_b)
        d.text((760, y + 48), desc, fill=(35, 45, 55), font=f_r)
        y += 155
    d.text((cx - 175, cy - 135), "PS", fill=(190, 45, 45), font=f_lg)
    d.text((cx + 120, cy - 135), "AS", fill=(45, 95, 165), font=f_lg)
    d.text((cx - 175, cy + 100), "PI", fill=(14, 130, 70), font=f_lg)
    d.text((cx + 110, cy + 100), "AI", fill=(180, 120, 15), font=f_lg)
    img.save(img_dir / "ear_tympanic_quadrants.png", format="PNG")

    # 2. Kiesselbach's Plexus (Nose)
    img, d = _new_diagram(
        "Nasal Septum Arterial Supply & Kiesselbach's Plexus",
        "Little's Area (Anteroinferior Septum) — Confluence of 4 Arterial Branches",
        (30, 92, 168),
    )
    # Septum trapezoid
    d.polygon([(140, 260), (540, 190), (620, 620), (120, 620)], fill=(250, 228, 224), outline=(145, 65, 75), width=4)
    # Kiesselbach highlight circle
    kx, ky = 250, 495
    d.ellipse([kx - 65, ky - 65, kx + 65, ky + 65], fill=(235, 70, 70, 60), outline=(200, 35, 35), width=5)
    # 4 vessels feeding Little's area
    vessels = [
        ((310, 200), (kx, ky - 15), "Anterior Ethmoidal Art. (ICA)", (210, 40, 40)),
        ((570, 380), (kx + 20, ky), "Sphenopalatine Art. (ECA)", (185, 30, 30)),
        ((470, 605), (kx + 12, ky + 20), "Greater Palatine Art. (ECA)", (170, 50, 30)),
        ((155, 595), (kx - 20, ky + 15), "Superior Labial Art. (Facial/ECA)", (200, 60, 20)),
    ]
    for p1, p2, _, col in vessels:
        d.line([p1, p2], fill=col, width=7)
    d.text((kx - 52, ky - 14), "Little's\nArea", fill=(255, 255, 255), font=f_b)
    # Explanatory panel
    d.rounded_rectangle([690, 160, 1150, 720], radius=16, fill=(255, 255, 255), outline=(30, 92, 168), width=3)
    d.text((715, 185), "4 Converging Arteries", fill=(30, 92, 168), font=f_lg)
    items = [
        "1. Anterior Ethmoidal Artery\n   (from Ophthalmic Artery -> ICA)",
        "2. Sphenopalatine Artery\n   (Main terminal Maxillary -> ECA)",
        "3. Greater Palatine Artery\n   (Ascending through incisive canal)",
        "4. Septal branch of Superior Labial\n   (from Facial Artery -> ECA)",
        "Clinical Note:\n• Posterior epistaxis >60 yrs:\n  Woodruff's plexus / Sphenopalatine.",
    ]
    yy = 240
    for txt in items:
        d.text((715, yy), txt, fill=(30, 40, 50), font=f_r)
        yy += 90
    img.save(img_dir / "nose_kiesselbach_plexus.png", format="PNG")

    # 3. Glottic Anatomy (Throat)
    img, d = _new_diagram(
        "Larynx & Glottis (Indirect Laryngoscopy View)",
        "True Vocal Cords, False Cords, Anterior Commissure, Arytenoids & Pyriform Sinus",
        (124, 58, 138),
    )
    cx, cy = 400, 465
    d.ellipse([cx - 245, cy - 270, cx + 245, cy + 270], fill=(246, 215, 215), outline=(145, 70, 90), width=5)
    # Epiglottis superiorly
    d.arc([cx - 125, cy - 235, cx + 125, cy - 110], start=180, end=360, fill=(225, 170, 140), width=22)
    # True vocal cords (pearly white V)
    d.polygon([(cx, cy - 140), (cx - 115, cy + 115), (cx - 75, cy + 125), (cx, cy - 110)], fill=(255, 255, 255), outline=(180, 180, 190), width=3)
    d.polygon([(cx, cy - 140), (cx + 115, cy + 115), (cx + 75, cy + 125), (cx, cy - 110)], fill=(255, 255, 255), outline=(180, 180, 190), width=3)
    # Glottic chink
    d.polygon([(cx, cy - 105), (cx - 65, cy + 115), (cx + 65, cy + 115)], fill=(45, 28, 35))
    # Arytenoids
    d.ellipse([cx - 125, cy + 100, cx - 55, cy + 165], fill=(235, 140, 145), outline=(150, 50, 65), width=3)
    d.ellipse([cx + 55, cy + 100, cx + 125, cy + 165], fill=(235, 140, 145), outline=(150, 50, 65), width=3)
    d.rounded_rectangle([690, 150, 1150, 740], radius=16, fill=(255, 255, 255), outline=(124, 58, 138), width=3)
    d.text((715, 175), "High-Yield Glottic Landmarks", fill=(124, 58, 138), font=f_lg)
    larynx_notes = [
        "• Epiglottis: Elastic cartilage; 'Thumb sign'\n  in pediatric acute epiglottitis (Hib).",
        "• True Vocal Cords: Stratified squamous\n  epithelium, Reinke's space underneath.",
        "• Only Abductor: Posterior cricoarytenoid\n  (Recurrent Laryngeal Nerve).",
        "• Cricothyroid: External SLN tensor.\n• Subglottic narrowest adult point vs\n  pediatric cricoid ring.",
        "• Pyriform Fossa: Common site of silent\n  hypopharyngeal CA & 'danger space' FB.",
    ]
    yy = 230
    for ln in larynx_notes:
        d.text((715, yy), ln, fill=(30, 40, 50), font=f_r)
        yy += 95
    img.save(img_dir / "throat_larynx_glottis.png", format="PNG")

    # 4. Audiogram Patterns (Ear)
    img, d = _new_diagram(
        "Pure-Tone Audiogram Diagnostic Patterns",
        "Conductive (AB Gap) vs Sensorineural vs Otosclerosis (Carhart's Notch 2 kHz) vs NIHL (4 kHz Dip)",
        (17, 108, 128),
    )
    gx, gy, gw, gh = 110, 170, 590, 520
    d.rounded_rectangle([gx, gy, gx + gw, gy + gh], radius=12, fill=(255, 255, 255), outline=(170, 185, 198), width=2)
    freqs = ["250", "500", "1k", "2k", "4k", "8k"]
    dbs = [0, 20, 40, 60, 80, 100]
    xs = [gx + 60 + i * 95 for i in range(6)]
    for i, f in enumerate(freqs):
        d.line([xs[i], gy + 20, xs[i], gy + gh - 30], fill=(228, 234, 240), width=2)
        d.text((xs[i] - 14, gy + gh - 26), f, fill=(70, 85, 98), font=f_r)
    for j, db in enumerate(dbs):
        yy = gy + 45 + j * 78
        d.line([gx + 35, yy, gx + gw - 20, yy], fill=(228, 234, 240), width=2)
        d.text((gx + 6, yy - 10), str(db), fill=(70, 85, 98), font=f_r)
    def db_y(val):
        return int(gy + 45 + (val / 100.0) * (5 * 78))
    # Otosclerosis BC (Carhart notch at 2kHz) & AC gap
    bc_oto = [(xs[i], db_y(v)) for i, v in enumerate([10, 15, 20, 35, 15, 15])]
    ac_oto = [(xs[i], db_y(v)) for i, v in enumerate([55, 55, 50, 50, 45, 45])]
    nihl_ac = [(xs[i], db_y(v)) for i, v in enumerate([10, 12, 15, 20, 65, 22])]
    d.line(bc_oto, fill=(20, 145, 90), width=5)
    d.line(ac_oto, fill=(215, 65, 65), width=5)
    d.line(nihl_ac, fill=(40, 95, 195), width=5)
    d.rounded_rectangle([735, 170, 1155, 690], radius=16, fill=(255, 255, 255), outline=(17, 108, 128), width=3)
    d.text((755, 195), "Pattern Guide", fill=(17, 108, 128), font=f_lg)
    patterns = [
        ("Red: Air Conduction (Otosclerosis)", (215, 65, 65), "Wide Air-Bone Gap (> 30 dB) in\nconductive fixation."),
        ("Green: Bone Cond. (Carhart Notch)", (20, 145, 90), "Characteristic 15 dB dip at 2000 Hz;\nreverses after stapedectomy."),
        ("Blue: NIHL Acoustic Dip", (40, 95, 195), "Symmetric notch maximal at 4 kHz\n(4000-6000 Hz) recovering at 8 kHz."),
    ]
    yy = 260
    for pt, pcol, pdesc in patterns:
        d.text((755, yy), pt, fill=pcol, font=f_b)
        d.text((755, yy + 30), pdesc, fill=(40, 50, 60), font=f_r)
        yy += 135
    img.save(img_dir / "ear_audiogram_patterns.png", format="PNG")
    print("Generated 4 medical diagram PNGs ->", img_dir)


if __name__ == "__main__":
    build_clinical_notes()
    build_past_papers()
    build_diagrams()
