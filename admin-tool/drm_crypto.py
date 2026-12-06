"""Cryptographic primitives for Offline ENT Prep DRM & One-Time Licensing.

Uses:
  - Ed25519 digital signatures (private signing key kept strictly in admin vault)
  - ECDSA P-256 device proof verification (verifies Android Keystore device requests)
  - RSA-2048 OAEP (SHA-256, MGF1-SHA1) CEK wrapping compatible with Android Keystore
  - AES-256-GCM per-customer content encryption with bound AAD & SHA-256 digests
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
import re
import sys
import time
import zipfile
import zlib
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import qrcode
from PIL import Image
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, ed25519, padding, rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

REPO_ROOT = Path(__file__).resolve().parent.parent
VAULT_DIR = Path(__file__).resolve().parent / "vault"
PRIVATE_KEY_PATH = VAULT_DIR / "ed25519_private.pem"
PUBLIC_KEY_PEM_PATH = VAULT_DIR / "ed25519_public.pem"
PUBLIC_KEY_B64_PATH = VAULT_DIR / "ed25519_public.b64"
PIN_CONFIG_FILENAME = "pin_config.json"
KOTLIN_PUBKEY_CONFIG = (
    REPO_ROOT
    / "android-app"
    / "app"
    / "src"
    / "main"
    / "kotlin"
    / "com"
    / "entprep"
    / "offline"
    / "drm"
    / "DrmPublicKeyConfig.kt"
)
KOTLIN_PIN_CONFIG = (
    REPO_ROOT
    / "android-app"
    / "app"
    / "src"
    / "main"
    / "kotlin"
    / "com"
    / "entprep"
    / "offline"
    / "drm"
    / "PinVaultConfig.kt"
)
ANDROID_BUNDLED_VAULT_ASSET = (
    REPO_ROOT
    / "android-app"
    / "app"
    / "src"
    / "main"
    / "assets"
    / "drm"
    / "bundled_vault.bin"
)

BUNDLED_CUSTOMER_ID = "BUNDLED-VAULT-V1"
BUNDLED_CUSTOMER_NAME = "Offline 6-Digit Activation"
BUNDLED_PACK_ID = "ENT-BUNDLED-PACK-V1"
PIN_PBKDF2_ITERATIONS = 65536

PRODUCT_SHORT_TAGS = {
    "ENT-PREP-COMPLETE": "C",
    "ENT-PREP-EAR": "E",
    "ENT-PREP-NOSE": "N",
    "ENT-PREP-THROAT": "T",
}
TAG_TO_PRODUCT_ID = {v: k for k, v in PRODUCT_SHORT_TAGS.items()}

sys.path.insert(0, str(REPO_ROOT / "scripts"))
import classify_chapters  # noqa: E402


ALL_SUBJECTS = ("Ear", "Nose", "Throat")
ALL_MATERIAL_TYPES = ("mcqs", "pdfs", "notes", "past_papers", "images")

PRODUCT_CATALOG: dict[str, dict[str, Any]] = {
    "ENT-PREP-COMPLETE": {
        "display_name": "ENT Prep Complete (Ear + Nose + Throat • 1,434 MCQs)",
        "subjects": ["Ear", "Nose", "Throat"],
        "default_amount": "2500 PKR",
    },
    "ENT-PREP-EAR": {
        "display_name": "Ear / Otology Module (437 MCQs)",
        "subjects": ["Ear"],
        "default_amount": "1000 PKR",
    },
    "ENT-PREP-NOSE": {
        "display_name": "Nose / Rhinology Module (382 MCQs)",
        "subjects": ["Nose"],
        "default_amount": "1000 PKR",
    },
    "ENT-PREP-THROAT": {
        "display_name": "Throat / Laryngology Module (615 MCQs)",
        "subjects": ["Throat"],
        "default_amount": "1000 PKR",
    },
}


def compress_for_qr(prefix: str, raw_json_utf8: str) -> str:
    comp = zlib.compress(raw_json_utf8.encode("utf-8"), level=9)
    return prefix + base64.urlsafe_b64encode(comp).decode("ascii").rstrip("=")


def decompress_from_qr(encoded_b64: str) -> str:
    return zlib.decompress(b64_decode(encoded_b64)).decode("utf-8")


def render_qr_image(payload: str, box_size: int = 7, border: int = 2) -> Image.Image:
    qr = qrcode.QRCode(
        version=None,
        error_correction=qrcode.constants.ERROR_CORRECT_L,
        box_size=box_size,
        border=border,
    )
    qr.add_data(payload)
    qr.make(fit=True)
    return qr.make_image(fill_color="black", back_color="white").convert("RGB")


def render_qr_png(payload: str, out_path: Path, box_size: int = 7) -> Path:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    render_qr_image(payload, box_size=box_size).save(out_path, format="PNG")
    return out_path


def b64_encode(raw: bytes) -> str:
    return base64.b64encode(raw).decode("ascii")


def b64_decode(txt: str) -> bytes:
    cleaned = "".join(txt.strip().split())
    # Accept both standard Base64 and URL-safe Base64 without padding
    if "-" in cleaned or "_" in cleaned:
        cleaned += "=" * (-len(cleaned) % 4)
        return base64.urlsafe_b64decode(cleaned)
    cleaned += "=" * (-len(cleaned) % 4)
    return base64.b64decode(cleaned)


def ensure_admin_keypair(vault_dir: Path = VAULT_DIR) -> tuple[ed25519.Ed25519PrivateKey, str]:
    """Load existing Admin Ed25519 keypair or create a new one strictly in admin vault."""
    vault_dir.mkdir(parents=True, exist_ok=True)
    priv_path = vault_dir / "ed25519_private.pem"
    pub_pem_path = vault_dir / "ed25519_public.pem"
    pub_b64_path = vault_dir / "ed25519_public.b64"

    if priv_path.exists():
        private_key = serialization.load_pem_private_key(
            priv_path.read_bytes(), password=None
        )
        assert isinstance(private_key, ed25519.Ed25519PrivateKey)
    else:
        private_key = ed25519.Ed25519PrivateKey.generate()
        priv_pem = private_key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        )
        priv_path.write_bytes(priv_pem)
        try:
            os.chmod(priv_path, 0o600)
        except OSError:
            pass

    public_key = private_key.public_key()
    pub_raw = public_key.public_bytes(
        encoding=serialization.Encoding.Raw,
        format=serialization.PublicFormat.Raw,
    )
    pub_b64 = b64_encode(pub_raw)
    pub_pem = public_key.public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    pub_pem_path.write_bytes(pub_pem)
    pub_b64_path.write_text(pub_b64, encoding="utf-8")
    return private_key, pub_b64


def sync_public_key_to_android(pub_b64: str, target_kt: Path = KOTLIN_PUBKEY_CONFIG) -> Path:
    """Embed ONLY the Ed25519 public verification key into the Android project.
    Never writes or embeds the private signing key in the APK.
    """
    target_kt.parent.mkdir(parents=True, exist_ok=True)
    fp = hashlib.sha256(b64_decode(pub_b64)).hexdigest()[:16].upper()
    kt_source = f'''package com.entprep.offline.drm

/**
 * Embedded Ed25519 PUBLIC verification key ONLY.
 * Generated by admin-tool/drm_crypto.py — NEVER embed private signing keys in the APK.
 * Public Key SHA-256 Fingerprint: {fp}
 */
object DrmPublicKeyConfig {{
  const val ED25519_PUBLIC_KEY_RAW_B64: String =
    "{pub_b64}"
  const val ED25519_PUBLIC_KEY_FINGERPRINT: String = "{fp}"
}}
'''
    target_kt.write_text(kt_source, encoding="utf-8")
    return target_kt


@dataclass
class VerifiedDeviceRequest:
    request_id: str
    product_id: str
    app_version: str
    content_package_id: str
    device_id: str
    device_label: str
    package_name: str
    signing_pub_spki_b64: str
    wrapping_pub_spki_b64: str
    customer_name: str
    customer_contact: str
    payment_reference: str
    is_replacement: bool
    nonce: str
    created_at_epoch_ms: int
    raw_json: str


def parse_and_verify_device_request(raw_input: str) -> VerifiedDeviceRequest:
    """Parse ENTREQZ1:<b64>, ENTREQ1:<b64>, or JSON file and verify its Keystore ECDSA self-signature."""
    text = raw_input.strip()
    if text.startswith("ENTREQZ1:"):
        text = decompress_from_qr(text[len("ENTREQZ1:"):])
    elif text.startswith("ENTREQ1:"):
        text = b64_decode(text[len("ENTREQ1:"):]).decode("utf-8")

    envelope = json.loads(text)
    if envelope.get("format") != "ENTREQ_V1":
        raise ValueError(f"Unsupported activation request format: {envelope.get('format')}")

    payload_bytes = b64_decode(envelope["payload_b64"])
    sig_bytes = b64_decode(envelope["device_signature_b64"])
    payload = json.loads(payload_bytes.decode("utf-8"))

    signing_pub_der = b64_decode(payload["signing_pub_spki_b64"])
    signing_pub = serialization.load_der_public_key(signing_pub_der)
    if not isinstance(signing_pub, ec.EllipticCurvePublicKey):
        raise ValueError("Device signing key is not an EC P-256 public key")

    # Verify ECDSA-SHA256 self-signature made by the student device's Android Keystore
    signing_pub.verify(sig_bytes, payload_bytes, ec.ECDSA(hashes.SHA256()))

    wrapping_pub_der = b64_decode(payload["wrapping_pub_spki_b64"])
    wrapping_pub = serialization.load_der_public_key(wrapping_pub_der)
    if not isinstance(wrapping_pub, rsa.RSAPublicKey):
        raise ValueError("Device wrapping key is not an RSA public key")

    req_id = payload.get("request_id") or f"REQ-LEGACY-{payload['device_id'][:8]}"
    prod_id = payload.get("product_id") or "ENT-PREP-COMPLETE"
    app_ver = payload.get("app_version") or "1.0.0"
    cp_id = payload.get("content_package_id") or "ENT-PACK-FULL-V1"

    return VerifiedDeviceRequest(
        request_id=req_id,
        product_id=prod_id,
        app_version=app_ver,
        content_package_id=cp_id,
        device_id=payload["device_id"],
        device_label=payload.get("device_label", "Android Device"),
        package_name=payload.get("package_name", "com.entprep.offline"),
        signing_pub_spki_b64=payload["signing_pub_spki_b64"],
        wrapping_pub_spki_b64=payload["wrapping_pub_spki_b64"],
        customer_name=payload.get("customer_name", ""),
        customer_contact=payload.get("customer_contact", ""),
        payment_reference=payload.get("payment_reference", ""),
        is_replacement=bool(payload.get("is_replacement", False)),
        nonce=payload.get("nonce", ""),
        created_at_epoch_ms=int(payload.get("created_at_epoch_ms", 0)),
        raw_json=json.dumps(envelope, indent=2),
    )


def generate_customer_cek() -> bytes:
    """Generate a unique 256-bit AES Content Encryption Key for one customer."""
    return os.urandom(32)


def wrap_cek_for_device(cek: bytes, wrapping_pub_spki_b64: str) -> bytes:
    """Wrap the customer's 32-byte CEK with the target device's Android Keystore RSA-2048 OAEP key.
    Uses SHA-256 digest + MGF1-SHA1 matching Android Keystore RSA/ECB/OAEPWithSHA-256AndMGF1Padding.
    """
    pub = serialization.load_der_public_key(b64_decode(wrapping_pub_spki_b64))
    if not isinstance(pub, rsa.RSAPublicKey):
        raise ValueError("Wrapping public key must be RSA")
    return pub.encrypt(
        cek,
        padding.OAEP(
            mgf=padding.MGF1(algorithm=hashes.SHA1()),
            algorithm=hashes.SHA256(),
            label=None,
        ),
    )


def sign_license_payload(
    private_key: ed25519.Ed25519PrivateKey,
    *,
    license_id: str,
    customer_id: str,
    customer_name: str,
    customer_email: str,
    payment_reference: str,
    purchased_subjects: list[str],
    purchased_material_types: list[str],
    license_epoch: int,
    device_id: str,
    device_signing_pub_spki_b64: str,
    device_wrapping_pub_spki_b64: str,
    customer_cek: bytes,
    content_pack_id: str,
    request_id: str = "",
    product_id: str = "ENT-PREP-COMPLETE",
    app_version: str = "1.0.0",
    issued_at_epoch_ms: int | None = None,
) -> tuple[str, str]:
    """Create Ed25519-signed `.entlic` JSON string and shareable `ENTLIC1:...` token."""
    wrapped_cek = wrap_cek_for_device(customer_cek, device_wrapping_pub_spki_b64)
    cek_sha256_b64 = b64_encode(hashlib.sha256(customer_cek).digest())

    payload_obj = {
        "schema_version": 1,
        "license_id": license_id,
        "request_id": request_id,
        "product_id": product_id,
        "app_version": app_version,
        "customer_id": customer_id,
        "customer_name": customer_name,
        "customer_email": customer_email,
        "purchase_type": "ONE_TIME_LIFETIME",
        "payment_status": "VERIFIED",
        "payment_reference": payment_reference,
        "purchased_subjects": purchased_subjects,
        "purchased_material_types": purchased_material_types,
        "license_epoch": int(license_epoch),
        "issued_at_epoch_ms": issued_at_epoch_ms or int(time.time() * 1000),
        "device_id": device_id,
        "device_signing_pub_spki_b64": device_signing_pub_spki_b64,
        "device_wrapping_pub_spki_b64": device_wrapping_pub_spki_b64,
        "cek_wrapped_b64": b64_encode(wrapped_cek),
        "cek_sha256_b64": cek_sha256_b64,
        "content_pack_id": content_pack_id,
    }
    payload_bytes = json.dumps(
        payload_obj, separators=(",", ":"), sort_keys=True, ensure_ascii=False
    ).encode("utf-8")
    sig_bytes = private_key.sign(payload_bytes)

    signed_envelope = {
        "format": "ENTPREP_LIC_V1",
        "payload_b64": b64_encode(payload_bytes),
        "signature_b64": b64_encode(sig_bytes),
    }
    lic_json = json.dumps(signed_envelope, indent=2, ensure_ascii=False)
    compact_token = "ENTLIC1:" + base64.urlsafe_b64encode(
        json.dumps(signed_envelope, separators=(",", ":")).encode("utf-8")
    ).decode("ascii").rstrip("=")
    return lic_json, compact_token


def make_license_qr_payload(lic_json: str) -> str:
    """Create compact zlib+base64url `ENTLICZ1:...` payload for scannable QR codes."""
    compact_envelope = json.dumps(json.loads(lic_json), separators=(",", ":"))
    return compress_for_qr("ENTLICZ1:", compact_envelope)


def verify_signed_license(lic_text: str, public_key_raw_b64: str) -> dict[str, Any]:
    """Verify an `.entlic` JSON, `ENTLIC1:`, or `ENTLICZ1:` QR token against a 32-byte Ed25519 public key."""
    text = lic_text.strip()
    if text.startswith("ENTLICZ1:"):
        text = decompress_from_qr(text[len("ENTLICZ1:"):])
    elif text.startswith("ENTLIC1:"):
        text = b64_decode(text[len("ENTLIC1:"):]).decode("utf-8")
    envelope = json.loads(text)
    if envelope.get("format") != "ENTPREP_LIC_V1":
        raise ValueError("Invalid license envelope format")

    payload_bytes = b64_decode(envelope["payload_b64"])
    sig_bytes = b64_decode(envelope["signature_b64"])
    pub = ed25519.Ed25519PublicKey.from_public_bytes(b64_decode(public_key_raw_b64))
    pub.verify(sig_bytes, payload_bytes)
    return json.loads(payload_bytes.decode("utf-8"))


def encrypt_aes_gcm_asset(
    cek: bytes,
    plaintext: bytes,
    *,
    customer_id: str,
    pack_id: str,
    asset_id: str,
    asset_type: str,
) -> tuple[bytes, str]:
    """Encrypt one content blob with AES-256-GCM + AAD binding customer, pack, asset & digest.
    Returns `(nonce_12B + ciphertext_and_tag, sha256_hex)`.
    """
    sha_hex = hashlib.sha256(plaintext).hexdigest()
    aad = f"{customer_id}|{pack_id}|{asset_id}|{asset_type}|{sha_hex}".encode("utf-8")
    nonce = os.urandom(12)
    ct = AESGCM(cek).encrypt(nonce, plaintext, aad)
    return nonce + ct, sha_hex


def build_encrypted_content_pack(
    output_pack_path: Path,
    *,
    customer_id: str,
    customer_name: str,
    pack_id: str,
    customer_cek: bytes,
    purchased_subjects: list[str],
    purchased_material_types: list[str],
    repo_root: Path = REPO_ROOT,
) -> dict[str, Any]:
    """Build per-customer AES-256-GCM `.entpack` ZIP containing purchased MCQs, PDFs, notes, past papers, and images."""
    allowed_subjects = set(ALL_SUBJECTS if "*" in purchased_subjects else purchased_subjects)
    allowed_types = set(ALL_MATERIAL_TYPES if "*" in purchased_material_types else purchased_material_types)

    manifest_assets: list[dict[str, Any]] = []
    encrypted_entries: list[tuple[str, bytes]] = []

    def add_encrypted_asset(
        asset_id: str,
        asset_type: str,
        subject: str,
        title: str,
        mime_type: str,
        raw_bytes: bytes,
        item_count: int = 1,
    ) -> None:
        blob, sha_hex = encrypt_aes_gcm_asset(
            customer_cek,
            raw_bytes,
            customer_id=customer_id,
            pack_id=pack_id,
            asset_id=asset_id,
            asset_type=asset_type,
        )
        enc_path = f"assets/{asset_id}.enc"
        encrypted_entries.append((enc_path, blob))
        manifest_assets.append({
            "asset_id": asset_id,
            "asset_type": asset_type,
            "subject": subject,
            "title": title,
            "mime_type": mime_type,
            "enc_file": enc_path,
            "plaintext_size": len(raw_bytes),
            "plaintext_sha256": sha_hex,
            "item_count": item_count,
        })

    # 1. MCQs (filtered by purchased_subjects, chapter-enriched cleanly)
    if "mcqs" in allowed_types:
        all_mcqs = json.loads((repo_root / "dataset" / "ent_mcqs_verified.json").read_text(encoding="utf-8"))
        filtered_mcqs = []
        for q in all_mcqs:
            if q["section"] in allowed_subjects:
                item = dict(q)
                item["chapter"] = classify_chapters.classify(q)
                filtered_mcqs.append(item)
        mcq_bytes = json.dumps(filtered_mcqs, ensure_ascii=False).encode("utf-8")
        add_encrypted_asset(
            asset_id="mcqs_verified",
            asset_type="mcqs",
            subject="ALL" if allowed_subjects == set(ALL_SUBJECTS) else ",".join(sorted(allowed_subjects)),
            title=f"Verified ENT MCQ Bank ({len(filtered_mcqs)} MCQs)",
            mime_type="application/json",
            raw_bytes=mcq_bytes,
            item_count=len(filtered_mcqs),
        )

    # 2. PDFs
    if "pdfs" in allowed_types:
        pdf_map = {
            "Ear": ("pdf_ear_pool", "Ear MCQ Pool PDF (71 pages)", "EAR_pool.pdf"),
            "Nose": ("pdf_nose_pool", "Nose MCQ Pool PDF (61 pages)", "NOSE_pool.pdf"),
            "Throat": ("pdf_throat_pool", "Throat MCQ Pool PDF (94 pages)", "THROAT_pool.pdf"),
        }
        for subj in ALL_SUBJECTS:
            if subj in allowed_subjects:
                aid, title, fname = pdf_map[subj]
                pdf_bytes = (repo_root / "pdfs" / fname).read_bytes()
                add_encrypted_asset(aid, "pdfs", subj, title, "application/pdf", pdf_bytes)

    # 3. High-Yield Clinical Notes
    if "notes" in allowed_types:
        all_notes = json.loads(
            (repo_root / "study-materials" / "notes" / "ent_clinical_notes.json").read_text(encoding="utf-8")
        )
        for n in all_notes:
            if n["subject"] in allowed_subjects:
                raw_note = json.dumps(n, ensure_ascii=False).encode("utf-8")
                add_encrypted_asset(
                    n["note_id"].lower().replace("-", "_"),
                    "notes",
                    n["subject"],
                    n["title"],
                    "application/json",
                    raw_note,
                    item_count=len(n.get("sections", [])),
                )

    # 4. Past Papers
    if "past_papers" in allowed_types:
        all_papers = json.loads(
            (repo_root / "study-materials" / "past_papers" / "ent_past_papers.json").read_text(encoding="utf-8")
        )
        for pp in all_papers:
            subj = pp["subject"]
            if subj in allowed_subjects or (subj == "ALL" and allowed_subjects == set(ALL_SUBJECTS)):
                raw_pp = json.dumps(pp, ensure_ascii=False).encode("utf-8")
                add_encrypted_asset(
                    pp["paper_id"].lower().replace("-", "_"),
                    "past_papers",
                    subj,
                    pp["title"],
                    "application/json",
                    raw_pp,
                    item_count=len(pp.get("items", [])),
                )

    # 5. Medical Reference Images
    if "images" in allowed_types:
        img_specs = [
            ("img_ear_tympanic", "Ear", "Tympanic Membrane Quadrants & Landmarks", "ear_tympanic_quadrants.png"),
            ("img_ear_audiogram", "Ear", "Pure-Tone Audiogram Diagnostic Patterns", "ear_audiogram_patterns.png"),
            ("img_nose_kiesselbach", "Nose", "Nasal Septum & Kiesselbach's Plexus", "nose_kiesselbach_plexus.png"),
            ("img_throat_glottis", "Throat", "Larynx & Glottic Landmarks Diagram", "throat_larynx_glottis.png"),
        ]
        for aid, subj, title, fname in img_specs:
            if subj in allowed_subjects:
                img_bytes = (repo_root / "study-materials" / "images" / fname).read_bytes()
                add_encrypted_asset(aid, "images", subj, title, "image/png", img_bytes)

    manifest = {
        "format": "ENTPACK_V1",
        "pack_id": pack_id,
        "customer_id": customer_id,
        "customer_name": customer_name,
        "created_at_epoch_ms": int(time.time() * 1000),
        "entitled_subjects": sorted(allowed_subjects),
        "entitled_material_types": sorted(allowed_types),
        "assets": manifest_assets,
    }
    manifest_bytes = json.dumps(manifest, indent=2, ensure_ascii=False).encode("utf-8")

    output_pack_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output_pack_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("manifest.json", manifest_bytes)
        for enc_path, blob in encrypted_entries:
            zf.writestr(enc_path, blob, compress_type=zipfile.ZIP_STORED)

    return manifest


def build_unified_activation_bundle(
    output_bundle_path: Path, license_json: str, pack_path: Path
) -> Path:
    """Create a 1-file `.entbundle` ZIP packaging `license.entlic` + `content.entpack`."""
    output_bundle_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output_bundle_path, "w", compression=zipfile.ZIP_STORED) as zf:
        zf.writestr("license.entlic", license_json.encode("utf-8"))
        zf.write(pack_path, arcname="content.entpack")
    return output_bundle_path


# ---------------- 100% OFFLINE 6-DIGIT PIN ACTIVATION SUPPORT ----------------

def _extract_pin_config_from_kotlin(kt_path: Path) -> tuple[str, str] | None:
    if not kt_path.exists():
        return None
    txt = kt_path.read_text(encoding="utf-8")
    m_pin = re.search(r'PIN_HMAC_SECRET_B64[^"]*"([^"]+)"', txt)
    m_vault = re.search(r'BUNDLED_VAULT_KEY_B64[^"]*"([^"]+)"', txt)
    if m_pin and m_vault:
        return m_pin.group(1).strip(), m_vault.group(1).strip()
    return None


def sync_pin_config_to_android(
    pin_hmac_secret_b64: str,
    bundled_vault_key_b64: str,
    *,
    target_kt: Path = KOTLIN_PIN_CONFIG,
    target_vault_bin: Path = ANDROID_BUNDLED_VAULT_ASSET,
    build_vault: bool = True,
) -> dict[str, Any]:
    """Write PinVaultConfig.kt + AES-256-GCM encrypted `assets/drm/bundled_vault.bin` for 6-digit offline mode."""
    secret_raw = b64_decode(pin_hmac_secret_b64)
    vault_key_raw = b64_decode(bundled_vault_key_b64)
    if len(vault_key_raw) != 32:
        raise ValueError("Bundled vault AES key must be 32 bytes")
    fp = hashlib.sha256(secret_raw + vault_key_raw).hexdigest()[:12].upper()

    manifest = None
    if build_vault:
        manifest = build_encrypted_content_pack(
            target_vault_bin,
            customer_id=BUNDLED_CUSTOMER_ID,
            customer_name=BUNDLED_CUSTOMER_NAME,
            pack_id=BUNDLED_PACK_ID,
            customer_cek=vault_key_raw,
            purchased_subjects=list(ALL_SUBJECTS),
            purchased_material_types=list(ALL_MATERIAL_TYPES),
        )

    target_kt.parent.mkdir(parents=True, exist_ok=True)
    kt_source = f'''package com.entprep.offline.drm

/**
 * Configuration for 100% offline 6-digit activation code + bundled AES-256-GCM study vault.
 * Distinct from the admin-only Ed25519 private signing key (which NEVER ships inside the APK).
 * Config SHA-256 Fingerprint: {fp}
 */
object PinVaultConfig {{
  const val PIN_HMAC_SECRET_B64: String =
    "{pin_hmac_secret_b64}"
  const val BUNDLED_VAULT_KEY_B64: String =
    "{bundled_vault_key_b64}"
  const val BUNDLED_CUSTOMER_ID: String = "{BUNDLED_CUSTOMER_ID}"
  const val BUNDLED_PACK_ID: String = "{BUNDLED_PACK_ID}"
  const val BUNDLED_VAULT_ASSET_PATH: String = "drm/bundled_vault.bin"
  const val PIN_PBKDF2_ITERATIONS: Int = {PIN_PBKDF2_ITERATIONS}
  const val PIN_CONFIG_FINGERPRINT: String = "{fp}"
}}
'''
    target_kt.write_text(kt_source, encoding="utf-8")
    return {
        "fingerprint": fp,
        "kotlin_config_path": str(target_kt),
        "bundled_vault_path": str(target_vault_bin),
        "asset_count": len(manifest["assets"]) if manifest else 0,
    }


def ensure_pin_config(
    vault_dir: Path = VAULT_DIR,
    *,
    sync_android: bool = False,
) -> dict[str, Any]:
    """Load or create 6-digit PIN derivation secret + bundled vault AES key in admin vault."""
    vault_dir.mkdir(parents=True, exist_ok=True)
    cfg_path = vault_dir / PIN_CONFIG_FILENAME

    if cfg_path.exists():
        data = json.loads(cfg_path.read_text(encoding="utf-8"))
        pin_b64 = data["pin_hmac_secret_b64"]
        vault_b64 = data["bundled_vault_key_b64"]
    else:
        hydrated = (
            _extract_pin_config_from_kotlin(KOTLIN_PIN_CONFIG)
            if vault_dir.resolve() == VAULT_DIR.resolve()
            else None
        )
        if hydrated:
            pin_b64, vault_b64 = hydrated
        else:
            pin_b64 = b64_encode(os.urandom(32))
            vault_b64 = b64_encode(os.urandom(32))
        cfg_path.write_text(
            json.dumps(
                {
                    "pin_hmac_secret_b64": pin_b64,
                    "bundled_vault_key_b64": vault_b64,
                },
                indent=2,
            ),
            encoding="utf-8",
        )
        try:
            os.chmod(cfg_path, 0o600)
        except OSError:
            pass

    fp = hashlib.sha256(b64_decode(pin_b64) + b64_decode(vault_b64)).hexdigest()[:12].upper()
    sync_meta: dict[str, Any] = {}
    if sync_android:
        sync_meta = sync_pin_config_to_android(pin_b64, vault_b64)
    return {
        "pin_hmac_secret_b64": pin_b64,
        "bundled_vault_key_b64": vault_b64,
        "fingerprint": fp,
        "config_path": str(cfg_path),
        **sync_meta,
    }


def normalize_device_short(device_id_or_short: str) -> str:
    cleaned = re.sub(r"[^0-9A-Za-z]", "", device_id_or_short.strip()).upper()
    if cleaned.startswith("ENT"):
        cleaned = cleaned[3:]
    if len(cleaned) < 8 or not re.fullmatch(r"[0-9A-F]+", cleaned[:8]):
        raise ValueError("Device reference must begin with at least 8 hex characters (0-9, A-F).")
    return cleaned[:8]


def format_short_request_code(
    device_id_or_short: str,
    product_id: str = "ENT-PREP-COMPLETE",
    epoch: int = 1,
) -> str:
    dev_short = normalize_device_short(device_id_or_short)
    tag = PRODUCT_SHORT_TAGS.get(product_id)
    if not tag:
        raise ValueError(f"Unsupported product_id for short code: {product_id}")
    ep = max(1, int(epoch))
    chk = hashlib.sha256(f"CHK|{dev_short}|{product_id}|{ep}".encode("utf-8")).hexdigest()[:2].upper()
    return f"ENT-{dev_short[:4]}-{dev_short[4:8]}-{tag}{ep}-{chk}"


def parse_short_request_code(
    raw_input: str,
    *,
    default_product_id: str = "ENT-PREP-COMPLETE",
    default_epoch: int = 1,
) -> dict[str, Any]:
    """Parse `ENT-XXXX-XXXX-C1-7B` short codes or bare 8..32 hex Device IDs."""
    text = raw_input.strip().upper()
    m = re.fullmatch(
        r"(?:ENT-)?([0-9A-F]{4})-?([0-9A-F]{4})(?:-?([CENT])(\d+)(?:-?([0-9A-F]{2}))?)?",
        text,
    )
    if m:
        dev_short = m.group(1) + m.group(2)
        tag = m.group(3)
        ep_str = m.group(4)
        chk = m.group(5)
        product_id = TAG_TO_PRODUCT_ID[tag] if tag else default_product_id
        epoch = int(ep_str) if ep_str else int(default_epoch)
        if chk:
            expected_chk = (
                hashlib.sha256(f"CHK|{dev_short}|{product_id}|{epoch}".encode("utf-8"))
                .hexdigest()[:2]
                .upper()
            )
            if not hmac.compare_digest(chk, expected_chk):
                raise ValueError(
                    f"Short device code checksum mismatch (got {chk}, expected {expected_chk}). Check for typos."
                )
        return {
            "short_code": format_short_request_code(dev_short, product_id, epoch),
            "device_short": dev_short,
            "product_id": product_id,
            "epoch": epoch,
        }

    # Bare full 16..32 hex Device ID
    if re.fullmatch(r"[0-9A-F]{8,64}", text):
        dev_short = text[:8]
        return {
            "short_code": format_short_request_code(dev_short, default_product_id, default_epoch),
            "device_short": dev_short,
            "product_id": default_product_id,
            "epoch": int(default_epoch),
        }

    raise ValueError(
        "Invalid Short Request Code. Expected e.g. ENT-4F9A-1C20-C1-B7 or 8+ hex Device ID."
    )


def compute_pin_for_device(
    device_id_or_short: str,
    product_id: str = "ENT-PREP-COMPLETE",
    epoch: int = 1,
    *,
    pin_hmac_secret_b64: str,
) -> str:
    """Compute a deterministic 6-digit offline activation PIN using PBKDF2-HMAC-SHA256 + RFC 4226 truncation."""
    dev_short = normalize_device_short(device_id_or_short)
    if product_id not in PRODUCT_SHORT_TAGS:
        raise ValueError(f"Unsupported product_id: {product_id}")
    ep = max(1, int(epoch))
    salt = f"ENTPREP-PIN-V1|{dev_short}|{product_id}|{ep}".encode("utf-8")
    dk = hashlib.pbkdf2_hmac(
        "sha256",
        pin_hmac_secret_b64.strip().encode("ascii"),
        salt,
        PIN_PBKDF2_ITERATIONS,
        dklen=32,
    )
    offset = dk[-1] & 0x0F
    binary = (
        ((dk[offset] & 0x7F) << 24)
        | ((dk[offset + 1] & 0xFF) << 16)
        | ((dk[offset + 2] & 0xFF) << 8)
        | (dk[offset + 3] & 0xFF)
    )
    return f"{binary % 1_000_000:06d}"
