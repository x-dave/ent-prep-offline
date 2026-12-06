import json
import re
from collections import Counter
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
VERIFIED_JSON = REPO_ROOT / "dataset" / "ent_mcqs_verified.json"

data = json.loads(VERIFIED_JSON.read_text(encoding="utf-8"))

EAR_CHAPTERS = [
    ("Facial Nerve & Otalgia", [
        r"bell'?s", r"ramsay", r"herpes zoster otic", r"facial\s*(nerve|palsy|paralysis|canal|paresthesia|asymmetry)",
        r"schirm[ei]r", r"geniculate", r"chorda tympani", r"referred\s*(otalgia|pain)",
        r"molar", r"otalgia", r"\bseventh\b", r"\b7th\b", r"\bvii\b",
        r"transverse fracture", r"longitudinal fracture", r"temporal bone fracture", r"petrous temporal",
        r"hitzelberger", r"stapedial reflex", r"stepedial", r"facialis",
    ]),
    ("Inner Ear, Vestibular & Audiology", [
        r"meniere", r"menier'?s", r"\bbppv\b", r"benign paroxysmal", r"epley", r"dix.?hallpike", r"hall.?pike",
        r"vestibular", r"labyrinth", r"otosclero", r"staped", r"carhart", r"schwart?z", r"paracusis", r"presbycusis",
        r"noise", r"acoustic trauma", r"ototoxic", r"gentam[yi]cin", r"cisplatin", r"streptomycin",
        r"acoustic neuroma", r"cerebello.?pontine", r"auditory brainstem",
        r"\bbera\b", r"\babr\b", r"\boae\b", r"otoacoustic", r"cochlea",
        r"semicircular", r"endolymph", r"endo\s*lymph", r"perilymph", r"hearing aid", r"speech frequen",
        r"auditory pathway", r"hearing loss", r"tuning fork", r"rinn?e", r"weber",
        r"tinnitus", r"vertigo", r"\bsnhl\b", r"sensorineural", r"sensory neural", r"alport", r"consanguinity",
        r"electrocochleography", r"pure tone audiometry", r"67\s*db", r"hearing evaluation", r"normally hearing",
        r"crista", r"caloric", r"recruitment", r"palatal myoclonus", r"understanding speech",
        r"deafness", r"balance", r"stria vascularis", r"nystagmus",
    ]),
    ("Chronic Otitis Media & Complications", [
        r"\bcsom\b", r"chronic supp?urative", r"chronic supperative", r"chronic som", r"cholesteatoma", r"colesteotoma",
        r"attic[oa]?\s*antral", r"tubo.?tympanic", r"mastoid", r"bezold", r"gradenigo", r"graenigo", r"petrositis",
        r"lateral sinus", r"sigmoid sinus", r"meningitis", r"brain abscess",
        r"temporal lobe", r"cerebellar abscess", r"extradural", r"extra dural",
        r"fistula\s*(test|sign)", r"glomus", r"rising sun", r"ossicul", r"myringoplasty",
        r"tuberculous otitis", r"squamous cell carcinoma", r"macewen", r"kernig", r"kerning",
        r"picket.?fence", r"long process of incus", r"tympanosclerosis", r"canal wall",
        r"pars flaccida", r"marginal perforation", r"central perforation", r"chronic specific otitis",
    ]),
    ("Acute & Serous Otitis Media", [
        r"acute\s*(suppurative\s*)?otitis media", r"\basom\b", r"otitis media with effusion", r"\bome\b",
        r"secretory otitis", r"secretary otitis", r"glue ear", r"serous otitis", r"acute otitis media",
        r"myringotomy", r"grommet", r"ventilation tube", r"tympanometry", r"type\s*b\b", r"impedence",
        r"type\s*c\b", r"cartwheel", r"bulging\s*(tympanic|drum)",
    ]),
    ("Tympanic Membrane, Middle Ear & Eustachian Tube", [
        r"eustachian", r"tympanic membrane", r"\bdrum\b", r"perforation", r"barotrauma",
        r"aero\s*otitis", r"middle ear", r"tensor tympani",
        r"oval window", r"epitympanum", r"functioning area", r"cone of light", r"retracted",
        r"myringitis", r"head mirror", r"patulous", r"aural",
    ]),
    ("External Ear & Auditory Canal", [
        r"external auditory", r"external acoustic", r"external ear", r"external meatus", r"otomycosis",
        r"aspergillus", r"furunc", r"frunculos", r"\bboil\b", r"\bwax\b", r"syringing", r"soda\s*glycerin",
        r"pinna", r"hematoma auris", r"cauliflower", r"keloid", r"pierced", r"blebs in the external",
        r"preauricular", r"malignant otitis externa", r"otitis externa", r"insect",
        r"plastic bead", r"foreign body", r"exostosis", r"keratosis obturans",
        r"concha", r"vagus", r"cough response", r"10th cranial", r"swimming",
        r"tragus", r"perichondritis", r"ear wash", r"sleeping outside",
    ]),
]

NOSE_CHAPTERS = [
    ("Nasal Polyps & Sinonasal Tumors", [
        r"polyp", r"antrochoanal", r"antro.?choanal", r"ethmoidal", r"angiofibroma", r"inverted papilloma",
        r"transitional\s*(cell\s*)?papilloma", r"sinonasal", r"carcinoma", r"adenocarcinoma",
        r"adenoid cystic", r"malignancy", r"hardwood", r"hard wood", r"furniture",
        r"fossa of rossenmuller", r"frog face", r"hyponasality", r"meningocele",
        r"samter", r"aspirin",
    ]),
    ("Paranasal Sinuses & Sinusitis", [
        r"sinusitis", r"rhinosinusitis", r"\bsinus\b", r"\bsinuses\b", r"\bfess\b", r"functional endoscop",
        r"caldwel+[\s-]*luc", r"antral", r"antrum", r"proof puncture", r"trephination", r"mucocele",
        r"pyocoele", r"pott'?s puffy", r"pots puffy", r"orbital", r"preseptal",
        r"middle meatus", r"inferior meatus", r"bulla ethmoidalis", r"hiatus semilunaris",
        r"mucormycosis", r"mucor", r"fungal", r"water'?s view", r"occipitomental",
        r"oroantral", r"molar", r"premolar", r"root filling", r"maxillary", r"frontal",
        r"ethmoid", r"sphenoid", r"telescopes", r"cavernous sinus",
    ]),
    ("Epistaxis, Trauma & CSF Rhinorrhea", [
        r"epistaxis", r"nosebleed", r"nose bleed", r"nose-bleed", r"little'?s", r"ki?es+ell?bach",
        r"nasal pack", r"cautery", r"\bcsf\b", r"cerebrospinal", r"transferrin",
        r"blow out", r"fracture", r"foreign body", r"\bf\.?b\.?\b", r"rhinolith",
        r"maggots", r"battery cell", r"fingernail", r"telangi?ectasia", r"rendu", r"ostler",
        r"heparin", r"dengue", r"eustachian catheter", r"asch", r"walsham",
        r"cribriform", r"unilateral foul.?smelling", r"discharge from nose",
    ]),
    ("Rhinitis & Granulomatous Diseases", [
        r"rhinitis", r"rhinophyma", r"wegener", r"wegner", r"c-anca",
        r"rhinoscleroma", r"lupus vulgaris", r"furunculosis", r"\bboil\b", r"vestibule",
        r"young'?s", r"ozaena", r"oznena", r"glucose in glycerine", r"common cold",
        r"allergic", r"\bige\b", r"house dust", r"skin prick", r"mast cell",
        r"immunotherapy", r"medicamentosa", r"vidian", r"sjogren", r"adenovirus",
        r"sneezing", r"anticholinergic", r"anti-cholinergic", r"rhinorrhea", r"nasal allergy",
    ]),
    ("Nasal Anatomy, Septum & Choanal Atresia", [
        r"septum", r"septal", r"\bdns\b", r"deviated nasal", r"\bsmr\b", r"sub mucosal", r"septoplasty",
        r"rhinoplasty", r"saddl\w+", r"hump", r"choanal atresia", r"bucconasal",
        r"newborn", r"cottle", r"nasal valve", r"dorsum", r"blood supply",
        r"lymphatic", r"mucosa", r"ph of nasal", r"congenital anomaly", r"external nose",
        r"turbinate", r"cocain", r"nasolacrimal", r"\blaser\b", r"cryoprobe", r"vibrissae",
    ]),
]

THROAT_CHAPTERS = [
    ("Larynx, Voice & Airway Management", [
        r"larynx", r"laryngeal", r"vocal cord", r"vocal nodule", r"vocal polyp",
        r"singer'?s", r"glottis", r"glottic", r"supraglottic", r"subglottic", r"transglottic", r"trans-glottic",
        r"epiglottis", r"epiglottitis", r"croup", r"laryngotracheo", r"laryngo.?tracheo", r"layngo", r"stridor",
        r"laryngomalacia", r"laryngocele", r"reinke", r"hoarseness", r"aphonia",
        r"dysphonia", r"puberphonia", r"presbylarynx", r"tracheostomy", r"tracheotomy",
        r"cricothyrotomy", r"cricoid", r"thyroid cartilage", r"arytenoid", r"cuneiform",
        r"posterior cricoarytenoid", r"cricothyroid", r"recurrent laryngeal", r"recurrent nerve",
        r"superior laryngeal", r"steeple sign", r"thumb sign", r"papilloma",
        r"he[ia]mlich", r"choked", r"adam'?s apple", r"crepitus", r"co2 laser", r"carbon dioxide",
        r"direct laryngoscopy", r"flexible laryngoscopy", r"intubation granuloma", r"verrucus",
        r"laryngoscleroma", r"subepithelial", r"wrestler", r"airway", r"\blaser\b", r"laryngitis",
        r"respiratory distress", r"bronchus",
    ]),
    ("Pharynx, Tonsils & Adenoids", [
        r"tonsil", r"adenoid", r"quinsy", r"peritonsillar", r"retropharyngeal", r"parapharyngeal",
        r"pharyngitis", r"pharyngeal", r"pharynx", r"nasopharyn", r"oropharyn", r"hypopharyn",
        r"pyriform", r"fossa of rosen", r"waldeyer", r"diphtheria", r"vincent",
        r"mononucleosis", r"monospot", r"epstein", r"hot potato", r"faucial",
        r"constrictor", r"killian", r"trotter", r"thorwald", r"obstructive sleep",
        r"cor pulmonale", r"jugulodigastric", r"glomerulonephritis", r"group a streptococ",
        r"agranulocytosis", r"leukemia", r"herpangina", r"koplik", r"angiofibroma", r"odynophagia",
    ]),
    ("Oral Cavity & Salivary Glands", [
        r"oral cavity", r"tongue", r"ranula", r"rannula", r"salivary", r"sialolithiasis",
        r"parotid", r"submandibular", r"frey", r"ludwig", r"aphthous", r"thrush",
        r"candid", r"leukoplakia", r"erythroplakia", r"submucosal fibrosis", r"submucous fibrosis",
        r"pleomorphic adenoma", r"mucoepidermoid", r"mumps", r"paramyxovirus",
        r"stenson", r"retromolar", r"geographical tongue", r"tongue tie", r"buccal",
        r"naswar", r"\bpan\b.*chewing", r"betel", r"behcet", r"behecet",
        r"herpes simplex", r"xerostomia", r"sjogren", r"commando", r"tooth",
        r"floor of mouth",
    ]),
    ("Esophagus, Neck Masses & Cross-Topic ENT", [
        r"esophagus", r"oesophagus", r"esophageal", r"esophagoscopy", r"dysphagia",
        r"plummer", r"achalasia", r"zenker", r"pharyngeal pouch", r"dohlman",
        r"rat.?tail", r"post.?cricoid", r"coin", r"corrosive", r"gerd", r"reflux",
        r"globus", r"thyroglossal", r"branchial", r"cystic hygroma", r"collar stud",
        r"neck mass", r"neck swelling", r"lymphadenopath", r"thyroid", r"rhabdomyosarcoma",
        r"maxillofacial", r"mastoid", r"facial nerve", r"bell'?s", r"gre?isinger", r"kernig",
        r"acoustic neuroma", r"keratosis obturan", r"kiesselbach", r"keisselbach",
        r"cribriform", r"nasolacrimal", r"sinus", r"sinusitis", r"antrochoanal", r"nasal",
        r"rhinophyma", r"blow out", r"insect", r"perichondritis", r"meniere", r"otosclero",
        r"open bite", r"posterior triangle", r"stapedectomy", r"arnold", r"jacobson",
        r"attic perforation", r"attico", r"external auditory",
    ]),
]

def classify(q):
    sec = q["section"]
    raw_text = (q["stem"] + " " + " ".join(q["options"])).lower().replace("’", "'").replace("`", "'")
    table = {"Ear": EAR_CHAPTERS, "Nose": NOSE_CHAPTERS, "Throat": THROAT_CHAPTERS}[sec]
    for ch_name, pats in table:
        for p in pats:
            if re.search(p, raw_text, re.I):
                return ch_name
    return {
        "Ear": "Cross-Topic & General Otology",
        "Nose": "Cross-Topic & General Rhinology",
        "Throat": "Esophagus, Neck Masses & Cross-Topic ENT",
    }[sec]

if __name__ == "__main__":
    counts = Counter()
    unmatched = []
    for q in data:
        ch = classify(q)
        counts[(q["section"], ch)] += 1
        if ch.startswith("Cross-Topic"):
            unmatched.append((q["id"], q["stem"][:90]))

    for (sec, ch), cnt in sorted(counts.items()):
        print(f"  {sec:6s} | {ch:48s} | {cnt:3d}")

    print(f"\nCross-Topic fallback count: {len(unmatched)}")
    for qid, st in unmatched:
        print(" ", qid, st)
