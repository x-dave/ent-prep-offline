import json
import os
import re
import zlib
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
PDF_DIR = REPO_ROOT / "pdfs"
WORK_DIR = REPO_ROOT / "scripts" / "work"
SCRATCH_DIR = WORK_DIR

PDF_FILES = {
    "ear_pdf": PDF_DIR / "EAR_pool.pdf",        # 71 pages
    "nose_pdf": PDF_DIR / "NOSE_pool.pdf",      # 61 pages
    "throat_pdf": PDF_DIR / "THROAT_pool.pdf",  # 94 pages
}


def parse_pdf_objects(data: bytes):
    """Parse all direct objects and /ObjStm compressed objects from a PDF."""
    objs = {}
    # Match direct objects: N G obj ... endobj
    # Be careful with streams containing binary data: find `stream\r?\n` and use /Length if available
    pos = 0
    obj_pat = re.compile(rb"(\d+)\s+(\d+)\s+obj\b")
    while True:
        m = obj_pat.search(data, pos)
        if not m:
            break
        oid = int(m.group(1))
        start = m.end()
        # Check if there's a stream before endobj
        endobj_idx = data.find(b"endobj", start)
        if endobj_idx == -1:
            break
        # Check if stream starts before endobj (specifically after a dict `>>`)
        # Note: if stream contains literal b'endobj' (rare in zlib), handle using /Length!
        chunk_head = data[start:start + 4096]
        sm = re.search(rb">>\s*stream\r?\n", chunk_head)
        if sm and (start + sm.start()) < endobj_idx:
            dict_bytes = data[start:start + sm.start() + 2].strip()
            stream_start = start + sm.end()
            # Try to read literal /Length N
            lm = re.search(rb"/Length\s+(\d+)(?!\s+\d+\s+R)", dict_bytes)
            if lm:
                slen = int(lm.group(1))
                stream_bytes = data[stream_start:stream_start + slen]
                after_stream = data.find(b"endobj", stream_start + slen)
                if after_stream == -1:
                    after_stream = endobj_idx
                pos = after_stream + 6
            else:
                endstream_idx = data.find(b"endstream", stream_start)
                stream_bytes = data[stream_start:endstream_idx].rstrip(b"\r\n")
                after_stream = data.find(b"endobj", endstream_idx)
                pos = after_stream + 6
            objs[oid] = (dict_bytes, stream_bytes)
        else:
            body = data[start:endobj_idx].strip()
            objs[oid] = (body, None)
            pos = endobj_idx + 6

    # Unpack /ObjStm objects
    for oid, (body, stream) in list(objs.items()):
        if stream is not None and b"/Type /ObjStm" in body or (stream is not None and b"/Type/ObjStm" in body):
            raw = zlib.decompress(stream) if b"/FlateDecode" in body else stream
            nm = re.search(rb"/N\s+(\d+)", body)
            fm = re.search(rb"/First\s+(\d+)", body)
            if not nm or not fm:
                continue
            n = int(nm.group(1))
            first = int(fm.group(1))
            header_nums = [int(x) for x in raw[:first].split()]
            pairs = [(header_nums[2 * i], header_nums[2 * i + 1]) for i in range(n)]
            for idx, (sub_oid, off) in enumerate(pairs):
                s_start = first + off
                s_end = first + pairs[idx + 1][1] if idx + 1 < n else len(raw)
                if sub_oid not in objs:
                    objs[sub_oid] = (raw[s_start:s_end].strip(), None)

    return objs


def get_ordered_pages(objs):
    """Walk the /Pages tree from the root /Catalog -> /Pages -> /Kids."""
    catalog = None
    for oid, (body, _) in objs.items():
        if re.search(rb"/Type\s*/Catalog\b", body):
            catalog = body
            break
    if catalog is None:
        raise RuntimeError("No /Catalog found")
    pm = re.search(rb"/Pages\s+(\d+)\s+0\s+R", catalog)
    root_pages_oid = int(pm.group(1))

    page_oids = []
    def walk(node_oid):
        body, _ = objs[node_oid]
        if re.search(rb"/Type\s*/Page\b(?!s)", body):
            page_oids.append(node_oid)
            return
        km = re.search(rb"/Kids\s*\[(.*?)\]", body, re.S)
        if km:
            for kid in re.findall(rb"(\d+)\s+0\s+R", km.group(1)):
                walk(int(kid))

    walk(root_pages_oid)
    return page_oids


def parse_tounicode_cmap(cmap_bytes: bytes):
    """Parse beginbfchar and beginbfrange mappings from a ToUnicode CMap."""
    text = cmap_bytes.decode("latin1", errors="replace")
    mapping = {}

    def hex_to_str(h):
        b = bytes.fromhex(h)
        if len(b) >= 2 and len(b) % 2 == 0:
            return b.decode("utf-16-be", errors="replace")
        return b.decode("latin1", errors="replace")

    for block in re.findall(r"beginbfchar(.*?)endbfchar", text, re.S):
        for src, dst in re.findall(r"<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>", block):
            mapping[int(src, 16)] = hex_to_str(dst)

    for block in re.findall(r"beginbfrange(.*?)endbfrange", text, re.S):
        # Match both <start> <end> <dstStart> and <start> <end> [<d1> <d2> ...]
        for m in re.finditer(r"<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*(?:<([0-9A-Fa-f]+)>|\[([^\]]+)\])", block):
            s = int(m.group(1), 16)
            e = int(m.group(2), 16)
            if m.group(3):
                base_val = int(m.group(3), 16)
                hex_len = len(m.group(3))
                for i, code in enumerate(range(s, e + 1)):
                    v = base_val + i
                    mapping[code] = hex_to_str(f"{v:0{hex_len}X}")
            elif m.group(4):
                dsts = re.findall(r"<([0-9A-Fa-f]+)>", m.group(4))
                for i, code in enumerate(range(s, e + 1)):
                    if i < len(dsts):
                        mapping[code] = hex_to_str(dsts[i])
    return mapping


def load_font_info(font_oid, objs, cache):
    if font_oid in cache:
        return cache[font_oid]
    body, _ = objs[font_oid]
    base_m = re.search(rb"/BaseFont\s*/([^\s/<>\[\]]+)", body)
    base_font = base_m.group(1).decode("latin1") if base_m else ""
    is_bold = ("Bold" in base_font) or ("bold" in base_font)
    is_symbol = ("Symbol" in base_font) or ("Wingdings" in base_font)
    is_type0 = b"/Subtype /Type0" in body or b"/Subtype/Type0" in body

    cmap = None
    tum = re.search(rb"/ToUnicode\s+(\d+)\s+0\s+R", body)
    if tum:
        td, ts = objs[int(tum.group(1))]
        if ts is not None:
            raw = zlib.decompress(ts) if b"/FlateDecode" in td else ts
            cmap = parse_tounicode_cmap(raw)

    # Also check /Encoding /Differences if any
    info = {
        "base_font": base_font,
        "bold": is_bold,
        "symbol": is_symbol,
        "type0": is_type0,
        "cmap": cmap,
    }
    cache[font_oid] = info
    return info


def decode_pdf_string(raw_bytes: bytes, is_hex: bool, font_info: dict):
    """Decode a PDF literal or hex string using the font's encoding or ToUnicode CMap."""
    if is_hex:
        h = re.sub(rb"\s+", b"", raw_bytes)
        if len(h) % 2 == 1:
            h += b"0"
        b = bytes.fromhex(h.decode("ascii"))
    else:
        # Unescape PDF literal string escapes
        out = bytearray()
        i = 0
        n = len(raw_bytes)
        while i < n:
            ch = raw_bytes[i]
            if ch == 92 and i + 1 < n:  # backslash
                nxt = raw_bytes[i + 1]
                if nxt == ord('n'):
                    out.append(10); i += 2
                elif nxt == ord('r'):
                    out.append(13); i += 2
                elif nxt == ord('t'):
                    out.append(9); i += 2
                elif nxt == ord('b'):
                    out.append(8); i += 2
                elif nxt == ord('f'):
                    out.append(12); i += 2
                elif nxt in (ord('('), ord(')'), ord('\\')):
                    out.append(nxt); i += 2
                elif nxt in (10, 13):
                    # line continuation
                    i += 2
                    if nxt == 13 and i < n and raw_bytes[i] == 10:
                        i += 1
                elif 48 <= nxt <= 55:
                    # octal 1-3 digits
                    oct_digits = bytes([nxt])
                    i += 2
                    for _ in range(2):
                        if i < n and 48 <= raw_bytes[i] <= 55:
                            oct_digits += bytes([raw_bytes[i]])
                            i += 1
                        else:
                            break
                    out.append(int(oct_digits, 8) & 0xFF)
                else:
                    out.append(nxt); i += 2
            else:
                out.append(ch); i += 1
        b = bytes(out)

    cmap = font_info.get("cmap")
    if font_info.get("type0") and cmap is not None:
        # 2-byte CID codes
        chars = []
        for i in range(0, len(b) - 1, 2):
            code = (b[i] << 8) | b[i + 1]
            if code in cmap:
                chars.append(cmap[code])
            else:
                chars.append(f"[?{code:04X}]")
        return "".join(chars)
    elif cmap is not None:
        chars = []
        for byte in b:
            if byte in cmap:
                chars.append(cmap[byte])
            else:
                chars.append(bytes([byte]).decode("cp1252", errors="replace"))
        return "".join(chars)
    else:
        return b.decode("cp1252", errors="replace")


def tokenize_content_stream(stream: bytes):
    """Yield tokens from a PDF content stream."""
    i = 0
    n = len(stream)
    while i < n:
        c = stream[i]
        # Whitespace
        if c in b" \t\r\n\x0c\x00":
            i += 1
            continue
        # Comment
        if c == ord('%'):
            nl = stream.find(b"\n", i)
            i = n if nl == -1 else nl + 1
            continue
        # Literal string (...)
        if c == ord('('):
            depth = 1
            j = i + 1
            while j < n and depth > 0:
                ch = stream[j]
                if ch == 92:  # backslash
                    j += 2
                    continue
                elif ch == ord('('):
                    depth += 1
                elif ch == ord(')'):
                    depth -= 1
                j += 1
            yield ("STR", stream[i + 1:j - 1])
            i = j
            continue
        # Dict << ... >> or Hex string <...>
        if c == ord('<'):
            if i + 1 < n and stream[i + 1] == ord('<'):
                yield ("OP", b"<<")
                i += 2
                continue
            j = stream.find(b">", i + 1)
            if j == -1:
                break
            yield ("HEX", stream[i + 1:j])
            i = j + 1
            continue
        if c == ord('>') and i + 1 < n and stream[i + 1] == ord('>'):
            yield ("OP", b">>")
            i += 2
            continue
        # Array brackets
        if c == ord('['):
            yield ("ARR_START", b"[")
            i += 1
            continue
        if c == ord(']'):
            yield ("ARR_END", b"]")
            i += 1
            continue
        # Name
        if c == ord('/'):
            j = i + 1
            while j < n and stream[j] not in b" \t\r\n\x0c\x00()<>[]{}/%":
                j += 1
            yield ("NAME", stream[i:j])
            i = j
            continue
        # Number or operator
        j = i + 1
        while j < n and stream[j] not in b" \t\r\n\x0c\x00()<>[]{}/%":
            j += 1
        tok = stream[i:j]
        yield ("WORD", tok)
        i = j


def parse_page_paragraphs(page_oid, objs, font_cache):
    """Extract ordered paragraphs with rich text runs (bold, color, x, y, symbol) from a page."""
    body, _ = objs[page_oid]
    # Gather /Font map from /Resources (either inline or indirect)
    res_body = body
    rm = re.search(rb"/Resources\s+(\d+)\s+0\s+R", body)
    if rm:
        res_body, _ = objs[int(rm.group(1))]
    font_map = {}
    fm = re.search(rb"/Font\s*<<(.*?)>>", res_body, re.S)
    if fm:
        for fname, foid in re.findall(rb"/([A-Za-z0-9_+-]+)\s+(\d+)\s+0\s+R", fm.group(1)):
            font_map[b"/" + fname] = load_font_info(int(foid), objs, font_cache)
    else:
        fm_ref = re.search(rb"/Font\s+(\d+)\s+0\s+R", res_body)
        if fm_ref:
            fb, _ = objs[int(fm_ref.group(1))]
            for fname, foid in re.findall(rb"/([A-Za-z0-9_+-]+)\s+(\d+)\s+0\s+R", fb):
                font_map[b"/" + fname] = load_font_info(int(foid), objs, font_cache)

    # Get content stream(s)
    streams = []
    cm_arr = re.search(rb"/Contents\s*\[(.*?)\]", body, re.S)
    if cm_arr:
        for coid in re.findall(rb"(\d+)\s+0\s+R", cm_arr.group(1)):
            cd, cs = objs[int(coid)]
            if cs is not None:
                streams.append(zlib.decompress(cs) if b"/FlateDecode" in cd else cs)
    else:
        cm = re.search(rb"/Contents\s+(\d+)\s+0\s+R", body)
        if cm:
            cd, cs = objs[int(cm.group(1))]
            if cs is not None:
                streams.append(zlib.decompress(cs) if b"/FlateDecode" in cd else cs)

    full_stream = b"\n".join(streams)

    # Walk tokens tracking graphics state (color, font, Tm) and MCID paragraphs
    paragraphs = []
    cur_para = None
    cur_mcid_stack = []

    state_stack = []
    cur_font = {"base_font": "", "bold": False, "symbol": False, "type0": False, "cmap": None}
    cur_font_size = 11.0
    cur_color = (0.0, 0.0, 0.0)
    cur_x = 0.0
    cur_y = 0.0

    operands = []
    in_array = False
    cur_array = []

    for kind, val in tokenize_content_stream(full_stream):
        if kind == "ARR_START":
            in_array = True
            cur_array = []
            continue
        if kind == "ARR_END":
            in_array = False
            operands.append(("ARR", cur_array))
            continue
        if in_array:
            cur_array.append((kind, val))
            continue

        if kind in ("STR", "HEX", "NAME"):
            operands.append((kind, val))
            continue

        if kind == "OP":
            operands.append((kind, val))
            continue

        # WORD: either number or operator
        if re.fullmatch(rb"[+-]?(?:\d+\.?\d*|\.\d+)", val):
            operands.append(("NUM", float(val)))
            continue

        op = val
        if op == b"q":
            state_stack.append((cur_font, cur_font_size, cur_color))
        elif op == b"Q":
            if state_stack:
                cur_font, cur_font_size, cur_color = state_stack.pop()
        elif op == b"g":
            if operands and operands[-1][0] == "NUM":
                g = operands[-1][1]
                cur_color = (round(g, 3), round(g, 3), round(g, 3))
        elif op == b"rg":
            nums = [v for k, v in operands[-3:] if k == "NUM"]
            if len(nums) == 3:
                cur_color = tuple(round(x, 3) for x in nums)
        elif op == b"Tf":
            if len(operands) >= 2 and operands[-2][0] == "NAME":
                fname = operands[-2][1]
                cur_font = font_map.get(fname, cur_font)
                if operands[-1][0] == "NUM":
                    cur_font_size = operands[-1][1]
        elif op == b"Tm":
            nums = [v for k, v in operands[-6:] if k == "NUM"]
            if len(nums) == 6:
                cur_x, cur_y = nums[4], nums[5]
        elif op in (b"Td", b"TD"):
            nums = [v for k, v in operands[-2:] if k == "NUM"]
            if len(nums) == 2:
                cur_x += nums[0]
                cur_y += nums[1]
        elif op == b"BDC":
            # Look for tag name (e.g., /P, /Span, /Artifact) and MCID
            tag = None
            mcid = None
            for idx_op, (ok, ov) in enumerate(operands):
                if ok == "NAME" and tag is None:
                    tag = ov.decode("latin1")
                if ok == "NAME" and ov == b"/MCID" and idx_op + 1 < len(operands) and operands[idx_op + 1][0] == "NUM":
                    mcid = int(operands[idx_op + 1][1])
            cur_mcid_stack.append((tag, mcid))
            if tag == "/P" and mcid is not None:
                cur_para = {"mcid": mcid, "runs": []}
                paragraphs.append(cur_para)
        elif op == b"BMC":
            tag = operands[0][1].decode("latin1") if operands and operands[0][0] == "NAME" else None
            cur_mcid_stack.append((tag, None))
        elif op == b"EMC":
            if cur_mcid_stack:
                tag, mcid = cur_mcid_stack.pop()
                if tag == "/P" and mcid is not None:
                    cur_para = None
        elif op in (b"Tj", b"TJ", b"'", b'"'):
            txt = ""
            if op == b"TJ":
                for ok, ov in operands:
                    if ok == "ARR":
                        parts = []
                        for ak, av in ov:
                            if ak == "STR":
                                parts.append(decode_pdf_string(av, False, cur_font))
                            elif ak == "HEX":
                                parts.append(decode_pdf_string(av, True, cur_font))
                            elif ak == "NUM":
                                # Large negative kerning can indicate a space in some PDFs,
                                # though Word usually emits actual spaces. Let's only check > 200 if needed.
                                pass
                        txt = "".join(parts)
            else:
                for ok, ov in reversed(operands):
                    if ok == "STR":
                        txt = decode_pdf_string(ov, False, cur_font)
                        break
                    elif ok == "HEX":
                        txt = decode_pdf_string(ov, True, cur_font)
                        break
            if txt:
                if cur_para is None:
                    cur_para = {"mcid": -1, "runs": []}
                    paragraphs.append(cur_para)
                cur_para["runs"].append({
                    "text": txt,
                    "bold": cur_font["bold"],
                    "symbol": cur_font["symbol"],
                    "size": round(cur_font_size, 2),
                    "color": list(cur_color),
                    "x": round(cur_x, 2),
                    "y": round(cur_y, 2),
                })

        operands = []

    return paragraphs


def extract_all():
    SCRATCH_DIR.mkdir(parents=True, exist_ok=True)
    summary = {}
    for key, pdf_path in PDF_FILES.items():
        data = pdf_path.read_bytes()
        objs = parse_pdf_objects(data)
        page_oids = get_ordered_pages(objs)
        font_cache = {}
        pages_out = []
        for pnum, poid in enumerate(page_oids, start=1):
            paras = parse_page_paragraphs(poid, objs, font_cache)
            # Keep ALL non-empty runs (including whitespace runs between highlights!)
            paras = [p for p in paras if p["runs"]]
            pages_out.append({"page": pnum, "paragraphs": paras})
        out_path = SCRATCH_DIR / f"{key}_extracted.json"
        out_path.write_text(json.dumps(pages_out, ensure_ascii=False, indent=2), encoding="utf-8")
        summary[key] = {
            "pages": len(pages_out),
            "paragraphs": sum(len(p["paragraphs"]) for p in pages_out),
            "out": str(out_path),
        }
        print(f"Extracted {key}: {summary[key]['pages']} pages, {summary[key]['paragraphs']} paragraphs")

    # Spot-check first 10 paragraphs of ear_pdf page 1
    ear_p1 = json.loads((SCRATCH_DIR / "ear_pdf_extracted.json").read_text(encoding="utf-8"))[0]
    print("\n--- Ear PDF Page 1 sample ---")
    for para in ear_p1["paragraphs"][:12]:
        joined = "".join(
            f"[{'B' if r['bold'] else 'R'}{'|S' if r['symbol'] else ''}|{r['color']}]{r['text']}"
            for r in para["runs"]
        )
        print(f"MCID {para['mcid']}: {joined[:160]}")


if __name__ == "__main__":
    extract_all()
