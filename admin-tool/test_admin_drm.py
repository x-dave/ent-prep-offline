"""End-to-end verification tests for the Python Admin DRM Tool & Encryption Packager."""

from __future__ import annotations

import base64
import hashlib
import json
import os
import tempfile
import unittest
import zipfile
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

import drm_crypto as dc
from admin_db import AdminVault


def _simulate_android_device(device_label: str) -> tuple[rsa.RSAPrivateKey, str, str]:
    """Simulate Android Keystore ECDSA signing keypair + RSA-2048 OAEP wrapping keypair."""
    ec_priv = ec.generate_private_key(ec.SECP256R1())
    rsa_priv = rsa.generate_private_key(public_exponent=65537, key_size=2048)

    ec_spki = ec_priv.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
    )
    rsa_spki = rsa_priv.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
    )
    device_id = hashlib.sha256(ec_spki).hexdigest()[:32]
    payload = {
        "device_id": device_id,
        "device_label": device_label,
        "package_name": "com.entprep.offline",
        "signing_pub_spki_b64": dc.b64_encode(ec_spki),
        "wrapping_pub_spki_b64": dc.b64_encode(rsa_spki),
        "nonce": os.urandom(16).hex(),
        "created_at_epoch_ms": 1796560000000,
    }
    payload_bytes = json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8")
    sig = ec_priv.sign(payload_bytes, ec.ECDSA(hashes.SHA256()))
    env = {
        "format": "ENTREQ_V1",
        "payload_b64": dc.b64_encode(payload_bytes),
        "device_signature_b64": dc.b64_encode(sig),
    }
    token = "ENTREQ1:" + base64.urlsafe_b64encode(
        json.dumps(env, separators=(",", ":")).encode("utf-8")
    ).decode("ascii").rstrip("=")
    return rsa_priv, device_id, token


class AdminDrmPipelineTests(unittest.TestCase):
    def test_activation_requests_inbox_approve_reject_and_qr_export(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tdir = Path(tmp)
            vault = AdminVault(
                db_path=tdir / "vault" / "admin.db",
                vault_dir=tdir / "vault",
                exports_dir=tdir / "exports",
            )
            key_info = vault.ensure_signing_keys(sync_android_kt=False)
            pub_b64 = key_info["public_key_b64"]

            _, dev_id, req_token = _simulate_android_device("OnePlus 12 / Android 15")
            imported = vault.import_activation_request(req_token)
            self.assertEqual(imported["status"], "PENDING")
            self.assertEqual(imported["device_id"], dev_id)

            # Cannot approve unverified payment
            with self.assertRaises(ValueError):
                vault.approve_activation_request(imported["request_id"])

            # Verify payment -> approve -> exports .entlic + QR PNG + .entbundle
            vault.verify_request_payment(
                imported["request_id"],
                amount_paid="2500 PKR",
                payment_method="Bank Transfer",
                payment_reference="IBFT-77123",
                customer_name="Dr. Sara Tariq",
                customer_contact="sara@med.edu",
            )
            art = vault.approve_activation_request(imported["request_id"])
            self.assertTrue(art.qr_path.exists())
            self.assertTrue(art.qr_payload.startswith("ENTLICZ1:"))
            lic_payload = dc.verify_signed_license(art.qr_payload, pub_b64)
            self.assertEqual(lic_payload["customer_name"], "Dr. Sara Tariq")

            # Reject workflow on second request
            _, _, req_token_2 = _simulate_android_device("Fake Req Device")
            imp2 = vault.import_activation_request(req_token_2)
            rej = vault.reject_activation_request(imp2["request_id"], "Unconfirmed payment")
            self.assertEqual(rej["status"], "REJECTED")
            with self.assertRaises(ValueError):
                vault.approve_activation_request(imp2["request_id"])
    def test_full_purchase_activation_encryption_and_device_replacement(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            tdir = Path(tmp)
            vault = AdminVault(
                db_path=tdir / "vault" / "admin.db",
                vault_dir=tdir / "vault",
                exports_dir=tdir / "exports",
            )
            key_info = vault.ensure_signing_keys(sync_android_kt=False)
            pub_b64 = key_info["public_key_b64"]

            # 1. Create two distinct customers -> must have distinct CEKs
            c1 = vault.create_customer("Dr. Ayesha Khan", "ayesha@example.edu")
            c2 = vault.create_customer("Dr. Bilal Ahmed", "bilal@example.edu")
            d1_info = vault.get_customer_details(c1)["customer"]
            d2_info = vault.get_customer_details(c2)["customer"]
            self.assertNotEqual(d1_info["cek_b64"], d2_info["cek_b64"])

            # 2. Record unverified one-time purchase -> verify blocking before payment confirmation
            p1 = vault.create_purchase(
                c1,
                amount_paid="2500 PKR",
                payment_reference="TXN-99881",
                purchased_subjects=["Ear", "Nose", "Throat"],
                verified=False,
            )
            rsa_dev1, dev1_id, req1_token = _simulate_android_device("Pixel 8 / Android 15")
            with self.assertRaises(ValueError):
                vault.authorize_device_and_issue(p1, req1_token)

            # 3. Verify payment & authorize Device 1
            vault.verify_payment(p1, "TXN-99881-CONFIRMED")
            art1 = vault.authorize_device_and_issue(p1, req1_token)
            self.assertEqual(art1.license_epoch, 1)
            self.assertTrue(art1.license_path.exists())
            self.assertTrue(art1.pack_path and art1.pack_path.exists())
            self.assertTrue(art1.bundle_path and art1.bundle_path.exists())

            # 4. Verify Ed25519 signature & tamper detection
            lic_payload = dc.verify_signed_license(art1.license_json, pub_b64)
            self.assertEqual(lic_payload["purchase_type"], "ONE_TIME_LIFETIME")
            self.assertEqual(lic_payload["device_id"], dev1_id)

            tampered_env = json.loads(art1.license_json)
            tampered_payload = json.loads(dc.b64_decode(tampered_env["payload_b64"]).decode("utf-8"))
            tampered_payload["customer_name"] = "Tampered Name"
            tampered_env["payload_b64"] = dc.b64_encode(json.dumps(tampered_payload).encode("utf-8"))
            with self.assertRaises(Exception):
                dc.verify_signed_license(json.dumps(tampered_env), pub_b64)

            # 5. Unwrap Customer CEK using Device 1 RSA private key & verify AES-256-GCM decryption
            unwrapped_cek = rsa_dev1.decrypt(
                dc.b64_decode(lic_payload["cek_wrapped_b64"]),
                padding.OAEP(
                    mgf=padding.MGF1(algorithm=hashes.SHA1()),
                    algorithm=hashes.SHA256(),
                    label=None,
                ),
            )
            self.assertEqual(
                dc.b64_encode(hashlib.sha256(unwrapped_cek).digest()),
                lic_payload["cek_sha256_b64"],
            )

            with zipfile.ZipFile(art1.pack_path, "r") as zf:
                manifest = json.loads(zf.read("manifest.json").decode("utf-8"))
                types_present = {a["asset_type"] for a in manifest["assets"]}
                self.assertEqual(types_present, {"mcqs", "pdfs", "notes", "past_papers", "images"})
                for asset in manifest["assets"]:
                    blob = zf.read(asset["enc_file"])
                    nonce, ct = blob[:12], blob[12:]
                    aad = f"{c1}|{manifest['pack_id']}|{asset['asset_id']}|{asset['asset_type']}|{asset['plaintext_sha256']}".encode("utf-8")
                    plain = AESGCM(unwrapped_cek).decrypt(nonce, ct, aad)
                    self.assertEqual(len(plain), asset["plaintext_size"])
                    self.assertEqual(hashlib.sha256(plain).hexdigest(), asset["plaintext_sha256"])

            # 6. Authorizing another device without Replace must fail
            rsa_dev2, dev2_id, req2_token = _simulate_android_device("Galaxy S24 / Android 15")
            with self.assertRaises(ValueError):
                vault.authorize_device_and_issue(p1, req2_token)

            # 7. Device replacement with CEK rotation -> old device revoked, new device epoch=2, old RSA key cannot unwrap
            art2 = vault.replace_device_and_reissue(
                p1, req2_token, reason="Phone lost", rotate_cek=True
            )
            self.assertEqual(art2.license_epoch, 2)
            lic2_payload = dc.verify_signed_license(art2.license_json, pub_b64)
            self.assertEqual(lic2_payload["device_id"], dev2_id)

            with self.assertRaises(Exception):
                rsa_dev1.decrypt(
                    dc.b64_decode(lic2_payload["cek_wrapped_b64"]),
                    padding.OAEP(mgf=padding.MGF1(hashes.SHA1()), algorithm=hashes.SHA256(), label=None),
                )
            cek2 = rsa_dev2.decrypt(
                dc.b64_decode(lic2_payload["cek_wrapped_b64"]),
                padding.OAEP(mgf=padding.MGF1(hashes.SHA1()), algorithm=hashes.SHA256(), label=None),
            )
            self.assertNotEqual(cek2, unwrapped_cek)

            detail = vault.get_customer_details(c1)
            statuses = {d["device_id"]: d["status"] for d in detail["devices"]}
            self.assertEqual(statuses[dev1_id], "REPLACED")
            self.assertEqual(statuses[dev2_id], "AUTHORIZED")


if __name__ == "__main__":
    unittest.main(verbosity=2)
