# Offline DRM & One-Time Purchase Licensing Architecture

**ENT Prep** implements an offline-first licensing and content protection system supporting **one-time lifetime purchases** without recurring subscriptions or a permanent backend server.

---

## 1. Security Model & Components

1. **Device-Bound Android Keystore Keys (`DeviceCryptoProvider.kt`)**
   - Each installation generates non-exportable asymmetric keys in `AndroidKeyStore` (TEE/StrongBox when available):
     - **ECDSA P-256 identity keypair** (`entprep_device_identity_ec`) for signing device activation requests (`ENTREQ1`) and proving live hardware key possession at startup and decryption time.
     - **RSA-2048 OAEP wrapping keypair** (`entprep_device_wrapping_rsa`, `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`) so a customer's Content Encryption Key (CEK) is wrapped specifically for that physical device.
     - **AES-256-GCM vault key** (`entprep_local_vault_aes`) sealing both the SQLCipher database passphrase (`filesDir/drm/sealed_db_key.json`) and the unwrapped customer CEK (`filesDir/drm/sealed_cek.json`).

2. **Ed25519 Signed Offline Licenses (`DrmLicenseVerifier.kt`)**
   - Admin Tool signs canonical UTF-8 license payloads using the **Admin Ed25519 Private Key** (`admin-tool/vault/ed25519_private.pem` — never stored in the APK or committed to git).
   - APK embeds **only** the 32-byte **Ed25519 Public Verification Key** in [`DrmPublicKeyConfig.kt`](../android-app/app/src/main/kotlin/com/entprep/offline/drm/DrmPublicKeyConfig.kt).
   - Every license enforces `"purchase_type": "ONE_TIME_LIFETIME"`, `"payment_status": "VERIFIED"`, target `device_id`, Keystore public keys, and a monotonic `license_epoch` anti-rollback counter.

3. **SQLCipher Encrypted Database (`EntDatabase.kt`)**
   - Opens Room SQLite via `net.zetetic.database.sqlcipher.SupportOpenHelperFactory` (`sqlcipher-android` `4.21.0`) with a random 32-byte key sealed by Android Keystore AES-256-GCM.
   - `AntiTamperInspector.isDatabaseFileEncryptedOnDisk()` confirms on disk that the SQLite header does not start with plaintext `"SQLite format 3"`.

4. **Per-Customer AES-256-GCM Protected Study Content (`admin-tool/drm_crypto.py` & `DrmManager.kt`)**
   - Each customer receives a unique 256-bit Content Encryption Key (`CEK`).
   - All study assets (**MCQs, PDFs, Clinical Notes, Past Papers, Medical Diagram PNGs**) are encrypted individually per customer with AES-256-GCM (`12-byte IV || ciphertext+16-byte tag`), bound AAD (`customer_id|pack_id|asset_id|asset_type|plaintext_sha256`), and SHA-256 digest checks.
   - Unencrypted MCQs and source PDFs are excluded from `app/src/main/assets/`.
   - Protected viewers (`StudyVaultScreens.kt`, `QuestionDetailScreen`, `ActiveQuizScreen`, `SessionReviewScreen`, `BookmarksScreen`, `IncorrectBankScreen`) enable Android `WindowManager.LayoutParams.FLAG_SECURE` (`SecureScreenEffect`) to discourage screenshots and screen capture.

> **Honest Security Scope**: Client-side DRM raises the bar significantly against casual redistribution, unauthorized device sharing, and file-system extraction, but no client-side DRM can be claimed impervious to physical device rooting or determined reverse engineering.

---

## 2. Launching & Using the Python Admin Tool (`admin-tool/`)

Requires Python 3.10+ and `cryptography` + `pillow`:

```bash
cd admin-tool
pip install cryptography pillow

# Launch Desktop Admin Dashboard (Tkinter)
python admin_dashboard.py
```

Or run scripted CLI workflows:

```bash
# 1. Generate Ed25519 admin keypair in admin-tool/vault/ and sync ONLY public key to APK
python admin_cli.py init-keys

# 2. Add customer (auto-generates unique 256-bit CEK) & record verified one-time purchase
python admin_cli.py add-customer --name "Dr. Ayesha Khan" --email "ayesha@med.edu"
python admin_cli.py add-purchase --customer-id CUST-... --amount "2500 PKR" --ref "TXN-1001" --subjects "Ear,Nose,Throat" --verified

# 3. Verify student's Device Activation Request (.entreq / ENTREQ1:...) and emit .entlic + .entpack + .entbundle
python admin_cli.py authorize-device --purchase-id PUR-... --request-file student.entreq

# 4. Device Replacement / Transfer (revokes old device, increments epoch, optional CEK rotation)
python admin_cli.py replace-device --purchase-id PUR-... --request-file new_device.entreq --reason "Phone upgrade" --rotate-cek
```

---

## 3. Manual Offline Request & Admin Communication Workflow

1. **Student Device Generates Request (`ActivationScreen.kt`)**
   - Selects target product (`ENT-PREP-COMPLETE`, `ENT-PREP-EAR`, `ENT-PREP-NOSE`, `ENT-PREP-THROAT`) and optional student details/payment ref.
   - App signs a unique `DeviceRequestPayload` (`request_id`, `product_id`, `app_version`, `content_package_id`, `device_id`, Keystore ECDSA + RSA public keys) using the device's `AndroidKeyStore` ECDSA key.
   - Displays a scannable compressed QR code (`ENTREQZ1:...`), exports clean `.json` via SAF, or shares via **WhatsApp / Email / Nearby Share** using `FileProvider` (`res/xml/file_paths.xml`).
2. **Admin Imports, Verifies Payment & Approves/Rejects (`admin_dashboard.py`)**
   - **Tab 1 (`Activation Requests Inbox`)** imports student `.json` files or `ENTREQ1:` / `ENTREQZ1:` WhatsApp tokens and verifies the Keystore ECDSA signature.
   - Admin inspects customer, payment, device, and product fields, clicks **Verify Payment**, and clicks **Approve & Generate Signed License** (or **Reject Request** with reason).
   - Approval records customer/purchase/device history in `admin_vault.db` and exports `.entlic`, a compressed scannable **License QR PNG** (`_qr.png`, `ENTLICZ1:...`), `.entpack`, and 1-file `.entbundle`.
3. **Student Activates 100% Offline**
   - Student picks `.entbundle`, or imports the `.entlic` file / License QR PNG screenshot (`QrCodeCodec` offline ZXing decoder) alongside `.entpack`.
   - App verifies the Ed25519 signature, proves hardware Keystore binding, unwraps the unique CEK, decrypts & verifies every AES-256-GCM study asset, populates the SQLCipher database, and unlocks permanently offline.

