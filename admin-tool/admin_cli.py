"""Command-line Admin Tool for ENT Prep Offline DRM, Activation Requests & Licensing."""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from admin_db import AdminVault


def main() -> None:
    parser = argparse.ArgumentParser(description="ENT Prep Offline DRM Admin CLI")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_keys = sub.add_parser("init-keys", help="Initialize Ed25519 keypair in admin vault and sync public key to APK")
    p_keys.add_argument("--no-sync", action="store_true", help="Do not overwrite DrmPublicKeyConfig.kt")

    sub.add_parser("build-apk-vault", help="Build encrypted APK bundled_vault.bin & sync PinVaultConfig.kt")

    p_pin = sub.add_parser("generate-pin", help="Verify payment & issue 6-digit offline activation code")
    p_pin.add_argument("--code", required=True, help="Student Short Code (ENT-XXXX-XXXX-C1-XX) or 8+ hex Device ID")
    p_pin.add_argument("--ref", required=True, help="NayaPay / bank payment receipt reference")
    p_pin.add_argument("--name", default="NayaPay Student")
    p_pin.add_argument("--contact", default="")
    p_pin.add_argument("--amount", default=None)
    p_pin.add_argument("--method", default="NayaPay")
    p_pin.add_argument("--product", default=None)
    p_pin.add_argument("--epoch", type=int, default=None)

    sub.add_parser("list-pins", help="List issued 6-digit activation codes")

    p_imp = sub.add_parser("import-request", help="Import & verify student activation request (.json / ENTREQ token)")
    p_imp.add_argument("--file", type=Path)
    p_imp.add_argument("--token")

    p_lreq = sub.add_parser("list-requests", help="List activation requests")
    p_lreq.add_argument("--status", default="ALL", choices=["ALL", "PENDING", "APPROVED", "REJECTED"])

    p_vpay = sub.add_parser("verify-request-payment", help="Manually verify payment on a pending request")
    p_vpay.add_argument("--request-id", required=True)
    p_vpay.add_argument("--amount", required=True)
    p_vpay.add_argument("--method", default="Bank Transfer")
    p_vpay.add_argument("--ref", required=True)
    p_vpay.add_argument("--name", default=None)
    p_vpay.add_argument("--contact", default=None)

    p_app = sub.add_parser("approve-request", help="Approve verified request and export signed .entlic + QR + .entbundle")
    p_app.add_argument("--request-id", required=True)
    p_app.add_argument("--replace-purchase-id", default=None)
    p_app.add_argument("--rotate-cek", action="store_true")

    p_rej = sub.add_parser("reject-request", help="Reject an activation request with reason")
    p_rej.add_argument("--request-id", required=True)
    p_rej.add_argument("--reason", required=True)

    p_add = sub.add_parser("add-customer", help="Create a customer with a unique AES-256 Content Encryption Key")
    p_add.add_argument("--name", required=True)
    p_add.add_argument("--email", default="")
    p_add.add_argument("--phone", default="")

    p_pur = sub.add_parser("add-purchase", help="Record a one-time lifetime purchase for a customer")
    p_pur.add_argument("--customer-id", required=True)
    p_pur.add_argument("--amount", required=True)
    p_pur.add_argument("--currency", default="PKR")
    p_pur.add_argument("--method", default="Bank Transfer")
    p_pur.add_argument("--ref", default="")
    p_pur.add_argument("--subjects", default="Ear,Nose,Throat")
    p_pur.add_argument("--verified", action="store_true")

    p_ver = sub.add_parser("verify-payment", help="Mark a one-time purchase payment as verified")
    p_ver.add_argument("--purchase-id", required=True)
    p_ver.add_argument("--ref", default=None)

    p_auth = sub.add_parser("authorize-device", help="Verify device activation request, encrypt pack, and sign .entlic")
    p_auth.add_argument("--purchase-id", required=True)
    p_auth.add_argument("--request-file", type=Path)
    p_auth.add_argument("--request-token")
    p_auth.add_argument("--license-only", action="store_true")

    p_rep = sub.add_parser("replace-device", help="Revoke old device, transfer license to new device, and increment epoch")
    p_rep.add_argument("--purchase-id", required=True)
    p_rep.add_argument("--request-file", type=Path)
    p_rep.add_argument("--request-token")
    p_rep.add_argument("--reason", default="Device replacement")
    p_rep.add_argument("--rotate-cek", action="store_true")

    p_rev = sub.add_parser("revoke-device", help="Revoke an authorized device")
    p_rev.add_argument("--purchase-id", required=True)
    p_rev.add_argument("--device-id", required=True)
    p_rev.add_argument("--reason", default="Admin revocation")

    sub.add_parser("list-customers", help="List customers, purchases, and bound devices")
    sub.add_parser("audit-log", help="Print admin audit log")

    args = parser.parse_args()
    vault = AdminVault()

    if args.cmd == "init-keys":
        print(json.dumps(vault.ensure_signing_keys(sync_android_kt=not args.no_sync), indent=2))
    elif args.cmd == "build-apk-vault":
        print(json.dumps(vault.ensure_pin_keys(sync_android=True), indent=2))
    elif args.cmd == "generate-pin":
        res = vault.issue_pin_activation(
            args.code,
            payment_reference=args.ref,
            customer_name=args.name,
            customer_contact=args.contact,
            amount_paid=args.amount,
            payment_method=args.method,
            product_id=args.product,
            epoch=args.epoch,
        )
        print(json.dumps(res, indent=2))
    elif args.cmd == "list-pins":
        print(json.dumps(vault.list_pin_activations(), indent=2))
    elif args.cmd == "import-request":
        raw = args.file.read_text(encoding="utf-8") if args.file else args.token
        if not raw:
            raise SystemExit("Provide --file or --token")
        print(json.dumps(vault.import_activation_request(raw), indent=2))
    elif args.cmd == "list-requests":
        print(json.dumps(vault.list_activation_requests(args.status), indent=2))
    elif args.cmd == "verify-request-payment":
        res = vault.verify_request_payment(
            args.request_id,
            amount_paid=args.amount,
            payment_method=args.method,
            payment_reference=args.ref,
            customer_name=args.name,
            customer_contact=args.contact,
        )
        print(json.dumps(res, indent=2))
    elif args.cmd == "approve-request":
        out = vault.approve_activation_request(
            args.request_id,
            replace_existing_purchase_id=args.replace_purchase_id,
            rotate_cek_on_replace=args.rotate_cek,
        )
        print(json.dumps({
            "license_id": out.license_id,
            "customer_id": out.customer_id,
            "device_id": out.device_id,
            "license_epoch": out.license_epoch,
            "short_code": out.short_code,
            "pin_code": out.pin_code,
            "license_path": str(out.license_path),
            "qr_path": str(out.qr_path),
            "pack_path": str(out.pack_path) if out.pack_path else None,
            "bundle_path": str(out.bundle_path) if out.bundle_path else None,
        }, indent=2))
    elif args.cmd == "reject-request":
        print(json.dumps(vault.reject_activation_request(args.request_id, args.reason), indent=2))
    elif args.cmd == "add-customer":
        print(f"Created customer: {vault.create_customer(args.name, args.email, args.phone)}")
    elif args.cmd == "add-purchase":
        subjects = [s.strip() for s in args.subjects.split(",") if s.strip()]
        pid = vault.create_purchase(
            args.customer_id,
            amount_paid=args.amount,
            currency=args.currency,
            payment_method=args.method,
            payment_reference=args.ref,
            purchased_subjects=subjects,
            verified=args.verified,
        )
        print(f"Recorded one-time purchase: {pid}")
    elif args.cmd == "verify-payment":
        vault.verify_payment(args.purchase_id, args.ref)
        print(f"Verified payment for {args.purchase_id}")
    elif args.cmd == "authorize-device":
        raw_req = args.request_file.read_text(encoding="utf-8") if args.request_file else args.request_token
        if not raw_req:
            raise SystemExit("Provide --request-file or --request-token")
        out = vault.authorize_device_and_issue(
            args.purchase_id, raw_req, build_pack_and_bundle=not args.license_only
        )
        print(json.dumps({
            "license_id": out.license_id,
            "customer_id": out.customer_id,
            "device_id": out.device_id,
            "license_epoch": out.license_epoch,
            "short_code": out.short_code,
            "pin_code": out.pin_code,
            "license_path": str(out.license_path),
            "qr_path": str(out.qr_path),
            "pack_path": str(out.pack_path) if out.pack_path else None,
            "bundle_path": str(out.bundle_path) if out.bundle_path else None,
        }, indent=2))
    elif args.cmd == "replace-device":
        raw_req = args.request_file.read_text(encoding="utf-8") if args.request_file else args.request_token
        if not raw_req:
            raise SystemExit("Provide --request-file or --request-token")
        out = vault.replace_device_and_reissue(
            args.purchase_id, raw_req, reason=args.reason, rotate_cek=args.rotate_cek
        )
        print(json.dumps({
            "license_id": out.license_id,
            "customer_id": out.customer_id,
            "new_device_id": out.device_id,
            "license_epoch": out.license_epoch,
            "license_path": str(out.license_path),
            "qr_path": str(out.qr_path),
            "pack_path": str(out.pack_path) if out.pack_path else None,
            "bundle_path": str(out.bundle_path) if out.bundle_path else None,
        }, indent=2))
    elif args.cmd == "revoke-device":
        vault.revoke_device(args.purchase_id, args.device_id, args.reason)
        print(f"Revoked {args.device_id}")
    elif args.cmd == "list-customers":
        print(json.dumps(vault.list_customers_summary(), indent=2))
    elif args.cmd == "audit-log":
        print(json.dumps(vault.list_audit_log(), indent=2))


if __name__ == "__main__":
    main()
