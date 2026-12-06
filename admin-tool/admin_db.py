"""Local SQLite Admin Vault for managing customers, one-time purchases,
device authorizations, device replacements, unique CEKs, and Ed25519 licenses.
"""

from __future__ import annotations

import hashlib
import json
import sqlite3
import time
import uuid
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterator

import drm_crypto as dc

DEFAULT_DB_PATH = dc.VAULT_DIR / "admin_vault.db"
EXPORTS_DIR = dc.VAULT_DIR / "exports"


@dataclass
class AuthorizationArtifacts:
    license_id: str
    customer_id: str
    purchase_id: str
    device_id: str
    license_epoch: int
    license_json: str
    compact_token: str
    qr_payload: str
    license_path: Path
    qr_path: Path
    pack_path: Path | None
    bundle_path: Path | None
    pin_code: str = ""
    short_code: str = ""


class AdminVault:
    def __init__(
        self,
        db_path: Path = DEFAULT_DB_PATH,
        vault_dir: Path = dc.VAULT_DIR,
        exports_dir: Path = EXPORTS_DIR,
    ) -> None:
        self.db_path = db_path
        self.vault_dir = vault_dir
        self.exports_dir = exports_dir
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.exports_dir.mkdir(parents=True, exist_ok=True)
        self._init_schema()

    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        conn = sqlite3.connect(str(self.db_path))
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys = ON;")
        try:
            with conn:
                yield conn
        finally:
            conn.close()

    def _init_schema(self) -> None:
        with self._connect() as conn:
            conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS customers (
                    customer_id TEXT PRIMARY KEY,
                    full_name TEXT NOT NULL,
                    email TEXT NOT NULL DEFAULT '',
                    phone TEXT NOT NULL DEFAULT '',
                    notes TEXT NOT NULL DEFAULT '',
                    cek_b64 TEXT NOT NULL,
                    cek_sha256_prefix TEXT NOT NULL,
                    created_at_ms INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS purchases (
                    purchase_id TEXT PRIMARY KEY,
                    customer_id TEXT NOT NULL REFERENCES customers(customer_id) ON DELETE CASCADE,
                    purchase_type TEXT NOT NULL DEFAULT 'ONE_TIME_LIFETIME',
                    amount_paid TEXT NOT NULL DEFAULT '0',
                    currency TEXT NOT NULL DEFAULT 'PKR',
                    payment_method TEXT NOT NULL DEFAULT 'Bank Transfer',
                    payment_reference TEXT NOT NULL DEFAULT '',
                    payment_verified INTEGER NOT NULL DEFAULT 0,
                    purchased_subjects_json TEXT NOT NULL,
                    purchased_materials_json TEXT NOT NULL,
                    content_pack_id TEXT NOT NULL,
                    pack_path TEXT NOT NULL DEFAULT '',
                    created_at_ms INTEGER NOT NULL,
                    verified_at_ms INTEGER
                );

                CREATE TABLE IF NOT EXISTS devices (
                    device_row_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    customer_id TEXT NOT NULL REFERENCES customers(customer_id) ON DELETE CASCADE,
                    purchase_id TEXT NOT NULL REFERENCES purchases(purchase_id) ON DELETE CASCADE,
                    device_id TEXT NOT NULL,
                    device_label TEXT NOT NULL,
                    signing_pub_spki_b64 TEXT NOT NULL,
                    wrapping_pub_spki_b64 TEXT NOT NULL,
                    status TEXT NOT NULL DEFAULT 'AUTHORIZED',
                    authorized_at_ms INTEGER NOT NULL,
                    revoked_at_ms INTEGER,
                    revoke_reason TEXT NOT NULL DEFAULT '',
                    replaced_by_device_id TEXT NOT NULL DEFAULT ''
                );

                CREATE TABLE IF NOT EXISTS issued_licenses (
                    license_id TEXT PRIMARY KEY,
                    customer_id TEXT NOT NULL REFERENCES customers(customer_id) ON DELETE CASCADE,
                    purchase_id TEXT NOT NULL REFERENCES purchases(purchase_id) ON DELETE CASCADE,
                    device_id TEXT NOT NULL,
                    license_epoch INTEGER NOT NULL,
                    content_pack_id TEXT NOT NULL,
                    license_json TEXT NOT NULL,
                    compact_token TEXT NOT NULL,
                    issued_at_ms INTEGER NOT NULL,
                    status TEXT NOT NULL DEFAULT 'ACTIVE'
                );

                CREATE TABLE IF NOT EXISTS activation_requests (
                    req_row_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    request_id TEXT NOT NULL UNIQUE,
                    customer_id TEXT NOT NULL DEFAULT '',
                    customer_name TEXT NOT NULL DEFAULT '',
                    customer_contact TEXT NOT NULL DEFAULT '',
                    product_id TEXT NOT NULL DEFAULT 'ENT-PREP-COMPLETE',
                    app_version TEXT NOT NULL DEFAULT '1.0.0',
                    content_package_id TEXT NOT NULL DEFAULT 'ENT-PACK-FULL-V1',
                    device_id TEXT NOT NULL,
                    device_label TEXT NOT NULL,
                    signing_pub_spki_b64 TEXT NOT NULL,
                    wrapping_pub_spki_b64 TEXT NOT NULL,
                    raw_request_json TEXT NOT NULL,
                    payment_method TEXT NOT NULL DEFAULT 'Bank Transfer',
                    amount_paid TEXT NOT NULL DEFAULT '2500 PKR',
                    payment_reference TEXT NOT NULL DEFAULT '',
                    payment_verified INTEGER NOT NULL DEFAULT 0,
                    is_replacement INTEGER NOT NULL DEFAULT 0,
                    status TEXT NOT NULL DEFAULT 'PENDING',
                    rejection_reason TEXT NOT NULL DEFAULT '',
                    license_id TEXT NOT NULL DEFAULT '',
                    created_at_ms INTEGER NOT NULL,
                    decided_at_ms INTEGER
                );

                CREATE TABLE IF NOT EXISTS pin_activations (
                    pin_row_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    short_code TEXT NOT NULL,
                    device_short TEXT NOT NULL,
                    product_id TEXT NOT NULL,
                    license_epoch INTEGER NOT NULL,
                    pin_code TEXT NOT NULL,
                    customer_id TEXT NOT NULL DEFAULT '',
                    purchase_id TEXT NOT NULL DEFAULT '',
                    customer_name TEXT NOT NULL DEFAULT '',
                    customer_contact TEXT NOT NULL DEFAULT '',
                    amount_paid TEXT NOT NULL DEFAULT '2500 PKR',
                    payment_method TEXT NOT NULL DEFAULT 'NayaPay',
                    payment_reference TEXT NOT NULL DEFAULT '',
                    request_id TEXT NOT NULL DEFAULT '',
                    created_at_ms INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS audit_log (
                    event_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    created_at_ms INTEGER NOT NULL,
                    action TEXT NOT NULL,
                    customer_id TEXT NOT NULL DEFAULT '',
                    details TEXT NOT NULL
                );
                """
            )

    def _log(self, conn: sqlite3.Connection, action: str, customer_id: str, details: str) -> None:
        conn.execute(
            "INSERT INTO audit_log (created_at_ms, action, customer_id, details) VALUES (?, ?, ?, ?)",
            (int(time.time() * 1000), action, customer_id, details),
        )

    def ensure_signing_keys(self, sync_android_kt: bool = True) -> dict[str, Any]:
        _, pub_b64 = dc.ensure_admin_keypair(self.vault_dir)
        fp = hashlib.sha256(dc.b64_decode(pub_b64)).hexdigest()[:16].upper()
        kt_path = None
        if sync_android_kt:
            kt_path = str(dc.sync_public_key_to_android(pub_b64))
        with self._connect() as conn:
            self._log(conn, "KEYS_INITIALIZED", "", f"Ed25519 Public Key FP={fp}")
        return {
            "public_key_b64": pub_b64,
            "fingerprint": fp,
            "private_key_path": str(self.vault_dir / "ed25519_private.pem"),
            "android_config_path": kt_path,
        }

    def create_customer(
        self, full_name: str, email: str = "", phone: str = "", notes: str = ""
    ) -> str:
        full_name = full_name.strip()
        if not full_name:
            raise ValueError("Customer full name is required.")
        now_ms = int(time.time() * 1000)
        cust_id = "CUST-" + uuid.uuid4().hex[:8].upper()
        cek = dc.generate_customer_cek()
        cek_b64 = dc.b64_encode(cek)
        cek_prefix = hashlib.sha256(cek).hexdigest()[:12].upper()

        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO customers (
                    customer_id, full_name, email, phone, notes, cek_b64, cek_sha256_prefix, created_at_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (cust_id, full_name, email.strip(), phone.strip(), notes.strip(), cek_b64, cek_prefix, now_ms),
            )
            self._log(
                conn,
                "CUSTOMER_CREATED",
                cust_id,
                f"Created customer '{full_name}' with unique AES-256 CEK ({cek_prefix})",
            )
        return cust_id

    def create_purchase(
        self,
        customer_id: str,
        *,
        amount_paid: str,
        currency: str = "PKR",
        payment_method: str = "Bank Transfer",
        payment_reference: str = "",
        purchased_subjects: list[str] | None = None,
        purchased_materials: list[str] | None = None,
        verified: bool = False,
    ) -> str:
        subjects = purchased_subjects or list(dc.ALL_SUBJECTS)
        materials = purchased_materials or list(dc.ALL_MATERIAL_TYPES)
        now_ms = int(time.time() * 1000)
        purchase_id = "PUR-" + uuid.uuid4().hex[:8].upper()
        pack_id = f"PACK-{customer_id}-{uuid.uuid4().hex[:4].upper()}"

        with self._connect() as conn:
            cust = conn.execute(
                "SELECT customer_id FROM customers WHERE customer_id = ?", (customer_id,)
            ).fetchone()
            if not cust:
                raise ValueError(f"Unknown customer_id: {customer_id}")
            conn.execute(
                """
                INSERT INTO purchases (
                    purchase_id, customer_id, purchase_type, amount_paid, currency,
                    payment_method, payment_reference, payment_verified,
                    purchased_subjects_json, purchased_materials_json, content_pack_id,
                    created_at_ms, verified_at_ms
                ) VALUES (?, ?, 'ONE_TIME_LIFETIME', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    purchase_id,
                    customer_id,
                    amount_paid.strip(),
                    currency.strip(),
                    payment_method.strip(),
                    payment_reference.strip(),
                    1 if verified else 0,
                    json.dumps(subjects),
                    json.dumps(materials),
                    pack_id,
                    now_ms,
                    now_ms if verified else None,
                ),
            )
            self._log(
                conn,
                "PURCHASE_RECORDED",
                customer_id,
                f"Purchase {purchase_id} ({subjects}) ref={payment_reference} verified={verified}",
            )
        return purchase_id

    def verify_payment(self, purchase_id: str, payment_reference: str | None = None) -> None:
        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM purchases WHERE purchase_id = ?", (purchase_id,)
            ).fetchone()
            if not row:
                raise ValueError(f"Unknown purchase_id: {purchase_id}")
            ref = payment_reference.strip() if payment_reference else row["payment_reference"]
            conn.execute(
                """
                UPDATE purchases
                SET payment_verified = 1, payment_reference = ?, verified_at_ms = ?
                WHERE purchase_id = ?
                """,
                (ref, now_ms, purchase_id),
            )
            self._log(
                conn,
                "PAYMENT_VERIFIED",
                row["customer_id"],
                f"Verified one-time payment for {purchase_id} (ref={ref})",
            )

    def _build_pack_for_purchase(
        self,
        conn: sqlite3.Connection,
        cust: sqlite3.Row,
        pur: sqlite3.Row,
        cek: bytes,
    ) -> Path:
        subjects = json.loads(pur["purchased_subjects_json"])
        materials = json.loads(pur["purchased_materials_json"])
        cust_dir = self.exports_dir / cust["customer_id"]
        cust_dir.mkdir(parents=True, exist_ok=True)
        pack_path = cust_dir / f"{pur['content_pack_id']}.entpack"

        dc.build_encrypted_content_pack(
            pack_path,
            customer_id=cust["customer_id"],
            customer_name=cust["full_name"],
            pack_id=pur["content_pack_id"],
            customer_cek=cek,
            purchased_subjects=subjects,
            purchased_material_types=materials,
        )
        conn.execute(
            "UPDATE purchases SET pack_path = ? WHERE purchase_id = ?",
            (str(pack_path), pur["purchase_id"]),
        )
        return pack_path

    def authorize_device_and_issue(
        self,
        purchase_id: str,
        raw_device_request: str,
        *,
        build_pack_and_bundle: bool = True,
    ) -> AuthorizationArtifacts:
        req = dc.parse_and_verify_device_request(raw_device_request)
        private_key, _ = dc.ensure_admin_keypair(self.vault_dir)

        with self._connect() as conn:
            pur = conn.execute(
                "SELECT * FROM purchases WHERE purchase_id = ?", (purchase_id,)
            ).fetchone()
            if not pur:
                raise ValueError(f"Unknown purchase_id: {purchase_id}")
            if pur["payment_verified"] != 1:
                raise ValueError("Payment must be verified before issuing an offline license.")
            cust = conn.execute(
                "SELECT * FROM customers WHERE customer_id = ?", (pur["customer_id"],)
            ).fetchone()
            assert cust is not None

            # Check if there is already an active device on this purchase
            active_dev = conn.execute(
                "SELECT * FROM devices WHERE purchase_id = ? AND status = 'AUTHORIZED'",
                (purchase_id,),
            ).fetchone()
            if active_dev and active_dev["device_id"] != req.device_id:
                raise ValueError(
                    f"Purchase {purchase_id} already has authorized device {active_dev['device_id']}. "
                    "Use Replace Device instead to transfer the license."
                )

            # Determine next monotonic license_epoch
            max_epoch_row = conn.execute(
                "SELECT COALESCE(MAX(license_epoch), 0) AS mx FROM issued_licenses WHERE purchase_id = ?",
                (purchase_id,),
            ).fetchone()
            next_epoch = int(max_epoch_row["mx"]) + 1
            now_ms = int(time.time() * 1000)

            if not active_dev:
                conn.execute(
                    """
                    INSERT INTO devices (
                        customer_id, purchase_id, device_id, device_label,
                        signing_pub_spki_b64, wrapping_pub_spki_b64, status, authorized_at_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, 'AUTHORIZED', ?)
                    """,
                    (
                        cust["customer_id"],
                        purchase_id,
                        req.device_id,
                        req.device_label,
                        req.signing_pub_spki_b64,
                        req.wrapping_pub_spki_b64,
                        now_ms,
                    ),
                )

            cek = dc.b64_decode(cust["cek_b64"])
            pack_path: Path | None = None
            if build_pack_and_bundle:
                pack_path = self._build_pack_for_purchase(conn, cust, pur, cek)
            elif pur["pack_path"] and Path(pur["pack_path"]).exists():
                pack_path = Path(pur["pack_path"])

            license_id = f"LIC-{cust['customer_id'][5:]}-E{next_epoch}-{uuid.uuid4().hex[:4].upper()}"
            subjects = json.loads(pur["purchased_subjects_json"])
            materials = json.loads(pur["purchased_materials_json"])
            lic_json, compact_token = dc.sign_license_payload(
                private_key,
                license_id=license_id,
                customer_id=cust["customer_id"],
                customer_name=cust["full_name"],
                customer_email=cust["email"],
                payment_reference=pur["payment_reference"],
                purchased_subjects=subjects,
                purchased_material_types=materials,
                license_epoch=next_epoch,
                device_id=req.device_id,
                device_signing_pub_spki_b64=req.signing_pub_spki_b64,
                device_wrapping_pub_spki_b64=req.wrapping_pub_spki_b64,
                customer_cek=cek,
                content_pack_id=pur["content_pack_id"],
                request_id=req.request_id,
                product_id=req.product_id,
                app_version=req.app_version,
                issued_at_epoch_ms=now_ms,
            )

            conn.execute(
                "UPDATE issued_licenses SET status = 'SUPERSEDED' WHERE purchase_id = ? AND status = 'ACTIVE'",
                (purchase_id,),
            )
            conn.execute(
                """
                INSERT INTO issued_licenses (
                    license_id, customer_id, purchase_id, device_id, license_epoch,
                    content_pack_id, license_json, compact_token, issued_at_ms, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE')
                """,
                (
                    license_id,
                    cust["customer_id"],
                    purchase_id,
                    req.device_id,
                    next_epoch,
                    pur["content_pack_id"],
                    lic_json,
                    compact_token,
                    now_ms,
                ),
            )
            self._log(
                conn,
                "LICENSE_ISSUED",
                cust["customer_id"],
                f"Issued {license_id} (epoch={next_epoch}) for device {req.device_id}",
            )

            cust_dir = self.exports_dir / cust["customer_id"]
            cust_dir.mkdir(parents=True, exist_ok=True)
            lic_path = cust_dir / f"{license_id}.entlic"
            lic_path.write_text(lic_json, encoding="utf-8")

            qr_payload = dc.make_license_qr_payload(lic_json)
            qr_path = cust_dir / f"{license_id}_qr.png"
            dc.render_qr_png(qr_payload, qr_path)

            bundle_path: Path | None = None
            if pack_path and pack_path.exists():
                bundle_path = cust_dir / f"{cust['customer_id']}_E{next_epoch}.entbundle"
                dc.build_unified_activation_bundle(bundle_path, lic_json, pack_path)

            pin_cfg = dc.ensure_pin_config(self.vault_dir, sync_android=False)
            short_code = dc.format_short_request_code(req.device_id, req.product_id, next_epoch)
            pin_code = dc.compute_pin_for_device(
                req.device_id,
                req.product_id,
                next_epoch,
                pin_hmac_secret_b64=pin_cfg["pin_hmac_secret_b64"],
            )

            return AuthorizationArtifacts(
                license_id=license_id,
                customer_id=cust["customer_id"],
                purchase_id=purchase_id,
                device_id=req.device_id,
                license_epoch=next_epoch,
                license_json=lic_json,
                compact_token=compact_token,
                qr_payload=qr_payload,
                license_path=lic_path,
                qr_path=qr_path,
                pack_path=pack_path,
                bundle_path=bundle_path,
                pin_code=pin_code,
                short_code=short_code,
            )

    def replace_device_and_reissue(
        self,
        purchase_id: str,
        new_device_request_raw: str,
        *,
        reason: str = "Device replacement",
        rotate_cek: bool = False,
    ) -> AuthorizationArtifacts:
        """Revoke currently bound device, bind replacement device Keystore keys,
        increment license_epoch, optionally rotate customer CEK, and issue new Ed25519 license.
        """
        req = dc.parse_and_verify_device_request(new_device_request_raw)
        private_key, _ = dc.ensure_admin_keypair(self.vault_dir)
        now_ms = int(time.time() * 1000)

        with self._connect() as conn:
            pur = conn.execute(
                "SELECT * FROM purchases WHERE purchase_id = ?", (purchase_id,)
            ).fetchone()
            if not pur:
                raise ValueError(f"Unknown purchase_id: {purchase_id}")
            if pur["payment_verified"] != 1:
                raise ValueError("Purchase payment is not verified.")
            cust = conn.execute(
                "SELECT * FROM customers WHERE customer_id = ?", (pur["customer_id"],)
            ).fetchone()
            assert cust is not None

            # Mark existing AUTHORIZED device(s) as REPLACED
            conn.execute(
                """
                UPDATE devices
                SET status = 'REPLACED', revoked_at_ms = ?, revoke_reason = ?, replaced_by_device_id = ?
                WHERE purchase_id = ? AND status = 'AUTHORIZED'
                """,
                (now_ms, reason.strip(), req.device_id, purchase_id),
            )
            # Mark prior active licenses SUPERSEDED
            conn.execute(
                "UPDATE issued_licenses SET status = 'SUPERSEDED' WHERE purchase_id = ? AND status = 'ACTIVE'",
                (purchase_id,),
            )

            # Optionally rotate CEK (e.g., lost/stolen phone) + update content_pack_id
            if rotate_cek:
                new_cek = dc.generate_customer_cek()
                new_cek_b64 = dc.b64_encode(new_cek)
                new_cek_prefix = hashlib.sha256(new_cek).hexdigest()[:12].upper()
                new_pack_id = f"PACK-{cust['customer_id']}-{uuid.uuid4().hex[:4].upper()}"
                conn.execute(
                    "UPDATE customers SET cek_b64 = ?, cek_sha256_prefix = ? WHERE customer_id = ?",
                    (new_cek_b64, new_cek_prefix, cust["customer_id"]),
                )
                conn.execute(
                    "UPDATE purchases SET content_pack_id = ? WHERE purchase_id = ?",
                    (new_pack_id, purchase_id),
                )
                # Refresh rows
                cust = conn.execute(
                    "SELECT * FROM customers WHERE customer_id = ?", (cust["customer_id"],)
                ).fetchone()
                pur = conn.execute(
                    "SELECT * FROM purchases WHERE purchase_id = ?", (purchase_id,)
                ).fetchone()

            self._log(
                conn,
                "DEVICE_REPLACED",
                cust["customer_id"],
                f"Replaced device for {purchase_id} -> {req.device_id} (reason='{reason}', rotate_cek={rotate_cek})",
            )

        return self.authorize_device_and_issue(
            purchase_id,
            new_device_request_raw,
            build_pack_and_bundle=rotate_cek or not bool(pur["pack_path"]),
        )

    def revoke_device(self, purchase_id: str, device_id: str, reason: str = "Admin revocation") -> None:
        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            pur = conn.execute(
                "SELECT customer_id FROM purchases WHERE purchase_id = ?", (purchase_id,)
            ).fetchone()
            cid = pur["customer_id"] if pur else ""
            conn.execute(
                """
                UPDATE devices SET status = 'REVOKED', revoked_at_ms = ?, revoke_reason = ?
                WHERE purchase_id = ? AND device_id = ? AND status = 'AUTHORIZED'
                """,
                (now_ms, reason, purchase_id, device_id),
            )
            conn.execute(
                """
                UPDATE issued_licenses SET status = 'REVOKED'
                WHERE purchase_id = ? AND device_id = ? AND status = 'ACTIVE'
                """,
                (purchase_id, device_id),
            )
            self._log(conn, "DEVICE_REVOKED", cid, f"Revoked {device_id} on {purchase_id}: {reason}")

    def list_customers_summary(self) -> list[dict[str, Any]]:
        with self._connect() as conn:
            rows = conn.execute(
                """
                SELECT
                    c.*,
                    (SELECT COUNT(*) FROM purchases p WHERE p.customer_id = c.customer_id) AS purchase_count,
                    (SELECT COUNT(*) FROM purchases p WHERE p.customer_id = c.customer_id AND p.payment_verified = 1) AS verified_purchases,
                    (SELECT COUNT(*) FROM devices d WHERE d.customer_id = c.customer_id AND d.status = 'AUTHORIZED') AS active_devices
                FROM customers c
                ORDER BY c.created_at_ms DESC
                """
            ).fetchall()
            return [dict(r) for r in rows]

    def get_customer_details(self, customer_id: str) -> dict[str, Any]:
        with self._connect() as conn:
            cust = conn.execute(
                "SELECT * FROM customers WHERE customer_id = ?", (customer_id,)
            ).fetchone()
            if not cust:
                raise ValueError(f"Unknown customer: {customer_id}")
            purchases = conn.execute(
                "SELECT * FROM purchases WHERE customer_id = ? ORDER BY created_at_ms DESC",
                (customer_id,),
            ).fetchall()
            devices = conn.execute(
                "SELECT * FROM devices WHERE customer_id = ? ORDER BY authorized_at_ms DESC",
                (customer_id,),
            ).fetchall()
            licenses = conn.execute(
                "SELECT * FROM issued_licenses WHERE customer_id = ? ORDER BY issued_at_ms DESC",
                (customer_id,),
            ).fetchall()
            return {
                "customer": dict(cust),
                "purchases": [dict(p) for p in purchases],
                "devices": [dict(d) for d in devices],
                "licenses": [dict(l) for l in licenses],
            }

    def list_audit_log(self, limit: int = 100) -> list[dict[str, Any]]:
        with self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM audit_log ORDER BY event_id DESC LIMIT ?", (limit,)
            ).fetchall()
            return [dict(r) for r in rows]

    # ---------------- ACTIVATION REQUESTS INBOX & APPROVAL WORKFLOW ----------------
    def import_activation_request(self, raw_input: str) -> dict[str, Any]:
        """Parse and cryptographically verify an imported student activation request JSON / QR token
        and insert it into `activation_requests` as PENDING."""
        req = dc.parse_and_verify_device_request(raw_input)
        prod_meta = dc.PRODUCT_CATALOG.get(
            req.product_id, dc.PRODUCT_CATALOG["ENT-PREP-COMPLETE"]
        )
        now_ms = req.created_at_epoch_ms or int(time.time() * 1000)

        with self._connect() as conn:
            existing = conn.execute(
                "SELECT * FROM activation_requests WHERE request_id = ?", (req.request_id,)
            ).fetchone()
            if existing:
                return dict(existing)

            # Match existing customer if device or email already known
            matched_cust_id = ""
            if req.customer_contact:
                c_row = conn.execute(
                    "SELECT customer_id FROM customers WHERE LOWER(email) = LOWER(?) LIMIT 1",
                    (req.customer_contact.strip(),),
                ).fetchone()
                if c_row:
                    matched_cust_id = c_row["customer_id"]
            if not matched_cust_id:
                d_row = conn.execute(
                    "SELECT customer_id FROM devices WHERE device_id = ? LIMIT 1", (req.device_id,)
                ).fetchone()
                if d_row:
                    matched_cust_id = d_row["customer_id"]

            conn.execute(
                """
                INSERT INTO activation_requests (
                    request_id, customer_id, customer_name, customer_contact,
                    product_id, app_version, content_package_id,
                    device_id, device_label, signing_pub_spki_b64, wrapping_pub_spki_b64,
                    raw_request_json, payment_method, amount_paid, payment_reference,
                    payment_verified, is_replacement, status, created_at_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'Bank Transfer', ?, ?, 0, ?, 'PENDING', ?)
                """,
                (
                    req.request_id,
                    matched_cust_id,
                    req.customer_name or "Unnamed Student",
                    req.customer_contact,
                    req.product_id,
                    req.app_version,
                    req.content_package_id,
                    req.device_id,
                    req.device_label,
                    req.signing_pub_spki_b64,
                    req.wrapping_pub_spki_b64,
                    req.raw_json,
                    prod_meta["default_amount"],
                    req.payment_reference,
                    1 if req.is_replacement else 0,
                    now_ms,
                ),
            )
            self._log(
                conn,
                "REQUEST_IMPORTED",
                matched_cust_id,
                f"Imported verified request {req.request_id} ({req.product_id}, app v{req.app_version}) for device {req.device_id}",
            )
            row = conn.execute(
                "SELECT * FROM activation_requests WHERE request_id = ?", (req.request_id,)
            ).fetchone()
            return dict(row)

    def verify_request_payment(
        self,
        request_id: str,
        *,
        amount_paid: str,
        payment_method: str,
        payment_reference: str,
        customer_name: str | None = None,
        customer_contact: str | None = None,
    ) -> dict[str, Any]:
        with self._connect() as conn:
            row = conn.execute(
                "SELECT * FROM activation_requests WHERE request_id = ?", (request_id,)
            ).fetchone()
            if not row:
                raise ValueError(f"Unknown activation request: {request_id}")
            if not payment_reference.strip():
                raise ValueError("Payment receipt / reference is required to verify payment.")
            cname = customer_name.strip() if customer_name and customer_name.strip() else row["customer_name"]
            ccontact = customer_contact.strip() if customer_contact is not None else row["customer_contact"]
            conn.execute(
                """
                UPDATE activation_requests
                SET payment_verified = 1,
                    amount_paid = ?,
                    payment_method = ?,
                    payment_reference = ?,
                    customer_name = ?,
                    customer_contact = ?
                WHERE request_id = ?
                """,
                (
                    amount_paid.strip(),
                    payment_method.strip(),
                    payment_reference.strip(),
                    cname,
                    ccontact,
                    request_id,
                ),
            )
            self._log(
                conn,
                "REQUEST_PAYMENT_VERIFIED",
                row["customer_id"],
                f"Verified manual payment for {request_id}: {amount_paid} via {payment_method} (ref={payment_reference})",
            )
            return dict(
                conn.execute(
                    "SELECT * FROM activation_requests WHERE request_id = ?", (request_id,)
                ).fetchone()
            )

    def approve_activation_request(
        self,
        request_id: str,
        *,
        replace_existing_purchase_id: str | None = None,
        rotate_cek_on_replace: bool = False,
    ) -> AuthorizationArtifacts:
        with self._connect() as conn:
            req_row = conn.execute(
                "SELECT * FROM activation_requests WHERE request_id = ?", (request_id,)
            ).fetchone()
            if not req_row:
                raise ValueError(f"Unknown activation request: {request_id}")
            if req_row["status"] == "REJECTED":
                raise ValueError("Rejected activation request cannot be approved.")
            if req_row["payment_verified"] != 1 and not replace_existing_purchase_id:
                raise ValueError("Verify manual payment before approving this activation request.")
            raw_json = req_row["raw_request_json"]

        # Branch A: Device replacement for an existing customer purchase
        if replace_existing_purchase_id:
            artifacts = self.replace_device_and_reissue(
                replace_existing_purchase_id,
                raw_json,
                reason=f"Approved replacement request {request_id}",
                rotate_cek=rotate_cek_on_replace,
            )
        else:
            cust_id = req_row["customer_id"]
            if not cust_id:
                cust_id = self.create_customer(
                    full_name=req_row["customer_name"] or "Verified Student",
                    email=req_row["customer_contact"],
                )
            prod_info = dc.PRODUCT_CATALOG.get(
                req_row["product_id"], dc.PRODUCT_CATALOG["ENT-PREP-COMPLETE"]
            )
            purchase_id = self.create_purchase(
                cust_id,
                amount_paid=req_row["amount_paid"],
                payment_method=req_row["payment_method"],
                payment_reference=req_row["payment_reference"],
                purchased_subjects=prod_info["subjects"],
                verified=True,
            )
            artifacts = self.authorize_device_and_issue(purchase_id, raw_json)

        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            conn.execute(
                """
                UPDATE activation_requests
                SET status = 'APPROVED',
                    customer_id = ?,
                    license_id = ?,
                    decided_at_ms = ?,
                    rejection_reason = ''
                WHERE request_id = ?
                """,
                (artifacts.customer_id, artifacts.license_id, now_ms, request_id),
            )
            self._log(
                conn,
                "REQUEST_APPROVED",
                artifacts.customer_id,
                f"Approved {request_id} -> issued {artifacts.license_id} for device {artifacts.device_id}",
            )
        return artifacts

    def reject_activation_request(self, request_id: str, reason: str) -> dict[str, Any]:
        reason_clean = reason.strip() or "Payment verification failed / Rejected by admin"
        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            req_row = conn.execute(
                "SELECT * FROM activation_requests WHERE request_id = ?", (request_id,)
            ).fetchone()
            if not req_row:
                raise ValueError(f"Unknown activation request: {request_id}")
            conn.execute(
                """
                UPDATE activation_requests
                SET status = 'REJECTED', rejection_reason = ?, decided_at_ms = ?
                WHERE request_id = ?
                """,
                (reason_clean, now_ms, request_id),
            )
            self._log(
                conn,
                "REQUEST_REJECTED",
                req_row["customer_id"],
                f"Rejected {request_id}: {reason_clean}",
            )
            return dict(
                conn.execute(
                    "SELECT * FROM activation_requests WHERE request_id = ?", (request_id,)
                ).fetchone()
            )

    def list_activation_requests(self, status_filter: str | None = None) -> list[dict[str, Any]]:
        with self._connect() as conn:
            if status_filter and status_filter != "ALL":
                rows = conn.execute(
                    "SELECT * FROM activation_requests WHERE status = ? ORDER BY created_at_ms DESC",
                    (status_filter,),
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT * FROM activation_requests ORDER BY created_at_ms DESC"
                ).fetchall()
            return [dict(r) for r in rows]

    # ---------------- 6-DIGIT OFFLINE PIN ACTIVATION WORKFLOW ----------------
    def ensure_pin_keys(self, sync_android: bool = False) -> dict[str, Any]:
        info = dc.ensure_pin_config(self.vault_dir, sync_android=sync_android)
        if sync_android:
            with self._connect() as conn:
                self._log(
                    conn,
                    "PIN_VAULT_SYNCED",
                    "",
                    f"Built bundled encrypted APK vault ({info.get('asset_count', 0)} assets) & PinVaultConfig FP={info['fingerprint']}",
                )
        return info

    def issue_pin_activation(
        self,
        raw_short_code_or_device: str,
        *,
        payment_reference: str,
        customer_name: str = "NayaPay Student",
        customer_contact: str = "",
        amount_paid: str | None = None,
        payment_method: str = "NayaPay",
        product_id: str | None = None,
        epoch: int | None = None,
        request_id: str = "",
    ) -> dict[str, Any]:
        """Verify manual payment receipt and generate an offline 6-digit activation code."""
        ref = payment_reference.strip()
        if not ref:
            raise ValueError("NayaPay payment receipt / reference is required before generating a 6-digit code.")

        parsed = dc.parse_short_request_code(
            raw_short_code_or_device,
            default_product_id=product_id or "ENT-PREP-COMPLETE",
            default_epoch=epoch or 1,
        )
        final_product = product_id or parsed["product_id"]
        final_epoch = int(epoch) if epoch is not None else int(parsed["epoch"])
        dev_short = parsed["device_short"]
        canonical_short = dc.format_short_request_code(dev_short, final_product, final_epoch)

        pin_cfg = dc.ensure_pin_config(self.vault_dir, sync_android=False)
        pin_code = dc.compute_pin_for_device(
            dev_short,
            final_product,
            final_epoch,
            pin_hmac_secret_b64=pin_cfg["pin_hmac_secret_b64"],
        )

        prod_meta = dc.PRODUCT_CATALOG.get(final_product, dc.PRODUCT_CATALOG["ENT-PREP-COMPLETE"])
        amt = amount_paid.strip() if amount_paid and amount_paid.strip() else prod_meta["default_amount"]
        cname = customer_name.strip() or f"Student ({dev_short})"
        ccontact = customer_contact.strip()
        pmethod = payment_method.strip() or "NayaPay"
        now_ms = int(time.time() * 1000)

        # Create/link customer & verified one-time purchase record cleanly
        cust_id = self.create_customer(full_name=cname, email=ccontact, phone=ccontact)
        purchase_id = self.create_purchase(
            cust_id,
            amount_paid=amt,
            payment_method=pmethod,
            payment_reference=ref,
            purchased_subjects=prod_meta["subjects"],
            verified=True,
        )

        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO pin_activations (
                    short_code, device_short, product_id, license_epoch, pin_code,
                    customer_id, purchase_id, customer_name, customer_contact,
                    amount_paid, payment_method, payment_reference, request_id, created_at_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    canonical_short,
                    dev_short,
                    final_product,
                    final_epoch,
                    pin_code,
                    cust_id,
                    purchase_id,
                    cname,
                    ccontact,
                    amt,
                    pmethod,
                    ref,
                    request_id,
                    now_ms,
                ),
            )
            self._log(
                conn,
                "PIN_CODE_ISSUED",
                cust_id,
                f"Issued 6-digit PIN for {canonical_short} ({final_product}, epoch={final_epoch}, ref={ref})",
            )

        whatsapp_reply = (
            f"Payment verified! Your ENT Prep 6-digit activation code is: {pin_code}\n"
            f"Device Code: {canonical_short}\n"
            f"Product: {prod_meta['display_name']}\n"
            f"Open ENT Prep -> enter {pin_code} under 'Activate with 6-Digit Code'."
        )
        return {
            "pin_code": pin_code,
            "short_code": canonical_short,
            "device_short": dev_short,
            "product_id": final_product,
            "license_epoch": final_epoch,
            "customer_id": cust_id,
            "purchase_id": purchase_id,
            "customer_name": cname,
            "amount_paid": amt,
            "payment_reference": ref,
            "whatsapp_reply": whatsapp_reply,
        }

    def list_pin_activations(self, limit: int = 100) -> list[dict[str, Any]]:
        with self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM pin_activations ORDER BY pin_row_id DESC LIMIT ?", (limit,)
            ).fetchall()
            return [dict(r) for r in rows]
