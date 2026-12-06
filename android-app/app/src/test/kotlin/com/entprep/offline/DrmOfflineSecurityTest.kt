package com.entprep.offline

import android.content.Context
import android.graphics.BitmapFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.entprep.offline.data.local.DatabaseInitializer
import com.entprep.offline.data.local.EntDatabase
import com.entprep.offline.data.local.SettingsRepository
import com.entprep.offline.drm.DeviceCryptoProvider
import com.entprep.offline.drm.DeviceIdentityInfo
import com.entprep.offline.drm.DrmGateState
import com.entprep.offline.drm.DrmLicenseVerifier
import com.entprep.offline.drm.DrmManager
import com.entprep.offline.drm.EntProductCatalog
import com.entprep.offline.drm.PinActivationCodec
import com.entprep.offline.drm.PinVaultConfig
import com.entprep.offline.drm.QrCodeCodec
import com.entprep.offline.drm.SealedBlob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.MGF1ParameterSpec
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Software JCA Keystore test double executing on host JVM (Robolectric) with exact cryptographic
 * parameters matching AndroidKeystoreCryptoProvider (EC P-256 + RSA-2048 OAEP(SHA-256/MGF1-SHA1) + AES-256-GCM).
 */
private class JvmKeystoreTestDouble(
  private val deviceLabel: String,
  private val hardwareIdSeed: String,
) : DeviceCryptoProvider {
  private val ecPair = KeyPairGenerator.getInstance("EC").run {
    initialize(ECGenParameterSpec("secp256r1"))
    generateKeyPair()
  }
  private val rsaPair = KeyPairGenerator.getInstance("RSA").run {
    initialize(2048)
    generateKeyPair()
  }
  private val aesMaster: SecretKey = KeyGenerator.getInstance("AES").run {
    init(256)
    generateKey()
  }

  override fun getOrCreateDeviceIdentity(): DeviceIdentityInfo {
    val ecSpki = ecPair.public.encoded
    val rsaSpki = rsaPair.public.encoded
    val devId = MessageDigest.getInstance("SHA-256")
      .digest("$hardwareIdSeed|com.entprep.offline|".toByteArray() + ecSpki)
      .take(16)
      .joinToString("") { "%02x".format(it) }
      .uppercase()
    return DeviceIdentityInfo(
      deviceId = devId,
      deviceLabel = deviceLabel,
      packageName = "com.entprep.offline",
      signingPubSpkiB64 = Base64.getEncoder().encodeToString(ecSpki),
      wrappingPubSpkiB64 = Base64.getEncoder().encodeToString(rsaSpki),
      isHardwareBacked = true,
    )
  }

  override fun signWithDeviceIdentityKey(data: ByteArray): ByteArray =
    Signature.getInstance("SHA256withECDSA").run {
      initSign(ecPair.private)
      update(data)
      sign()
    }

  override fun unwrapCekWithDeviceKey(wrappedCek: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
    val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    cipher.init(Cipher.DECRYPT_MODE, rsaPair.private, oaep)
    return cipher.doFinal(wrappedCek)
  }

  override fun sealSecretLocally(plaintext: ByteArray): SealedBlob {
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, aesMaster, GCMParameterSpec(128, iv))
    val ct = cipher.doFinal(plaintext)
    return SealedBlob(
      ivB64 = Base64.getEncoder().encodeToString(iv),
      ciphertextB64 = Base64.getEncoder().encodeToString(ct),
    )
  }

  override fun unsealSecretLocally(blob: SealedBlob): ByteArray {
    val iv = Base64.getDecoder().decode(blob.ivB64)
    val ct = Base64.getDecoder().decode(blob.ciphertextB64)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, aesMaster, GCMParameterSpec(128, iv))
    return cipher.doFinal(ct)
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DrmOfflineSecurityTest {
  private lateinit var context: Context
  private lateinit var database: EntDatabase
  private lateinit var dataStoreFile: File
  private lateinit var settingsRepo: SettingsRepository

  @Before
  fun setup() {
    EntDatabase.resetForTesting()
    context = ApplicationProvider.getApplicationContext()
    database = EntDatabase.buildForTesting(context, openHelperFactory = null, inMemory = true)
    dataStoreFile = File(context.filesDir, "drm_test_${UUID.randomUUID()}.preferences_pb")
    settingsRepo = SettingsRepository(PreferenceDataStoreFactory.create { dataStoreFile })
  }

  @After
  fun tearDown() {
    EntDatabase.resetForTesting()
    dataStoreFile.delete()
    File(context.filesDir, "drm").deleteRecursively()
  }

  private fun findRepoRoot(): File {
    val cwd = File(System.getProperty("user.dir") ?: ".")
    return listOf(cwd, File(cwd, ".."), File(cwd, "../..")).first {
      File(it, "admin-tool/admin_db.py").exists()
    }
  }

  private fun runAdminPython(script: String, vararg args: String): String {
    val repoRoot = findRepoRoot()
    val cmd = listOf("python", "-c", script) + args
    val pb = ProcessBuilder(cmd).directory(File(repoRoot, "admin-tool"))
    pb.redirectErrorStream(true)
    val proc = pb.start()
    val out = proc.inputStream.bufferedReader().readText()
    val code = proc.waitFor()
    if (code != 0) {
      fail("Python admin script exited $code:\n$out")
    }
    return out
  }

  @Test
  fun noPrivateKeyPresentInAndroidAppSourceOrAssets() {
    val repoRoot = findRepoRoot()
    val androidSrc = File(repoRoot, "android-app")
    val pemFiles = androidSrc.walkTopDown()
      .filter { it.isFile && (it.extension == "pem" || it.extension == "key") }
      .toList()
    assertTrue("No private key files allowed inside android-app: $pemFiles", pemFiles.isEmpty())

    val ktFiles = File(androidSrc, "app/src/main/kotlin").walkTopDown()
      .filter { it.isFile && it.extension == "kt" }
      .toList()
    for (f in ktFiles) {
      val txt = f.readText()
      assertFalse("Private key PEM header found in ${f.name}", txt.contains("BEGIN PRIVATE KEY"))
    }
  }

  @Test
  fun crossPlatformOfflineActivationDecryptionTamperAndDeviceTransfer(): Unit = runBlocking {
    val dev1Crypto = JvmKeystoreTestDouble("Pixel 8 Pro", "ANDROID_ID_1")
    val dev2Crypto = JvmKeystoreTestDouble("Galaxy S24", "ANDROID_ID_2")
    val (_, req1Token) = dev1Crypto.buildSignedActivationRequest()
    val (_, req2Token) = dev2Crypto.buildSignedActivationRequest()

    val tempVaultDir = File(context.cacheDir, "py_admin_vault_${UUID.randomUUID()}").apply { mkdirs() }
    try {
      // Run real Python AdminVault to generate keys, authorize Device 1, and issue .entlic + .entpack + replacement Device 2 license
      val pyDriver = """
import json, sys
from pathlib import Path
import drm_crypto as dc
from admin_db import AdminVault

vroot = Path(sys.argv[1])
req1 = sys.argv[2]
req2 = sys.argv[3]

vault = AdminVault(db_path=vroot/'admin.db', vault_dir=vroot, exports_dir=vroot/'exports')
keys = vault.ensure_signing_keys(sync_android_kt=False)

# Customer 1: Full Bundle (Ear, Nose, Throat)
c1 = vault.create_customer('Dr. Ayesha Khan', 'ayesha@med.edu')
p1 = vault.create_purchase(c1, amount_paid='2500 PKR', payment_reference='TXN-1001', purchased_subjects=['Ear','Nose','Throat'], verified=True)
a1 = vault.authorize_device_and_issue(p1, req1)

# Partial Entitlement Customer 2 (Ear only on Device 1)
c2 = vault.create_customer('Student Partial', 'partial@med.edu')
p2 = vault.create_purchase(c2, amount_paid='900 PKR', payment_reference='TXN-1002', purchased_subjects=['Ear'], verified=True)
a_partial = vault.authorize_device_and_issue(p2, req1)

# Transfer Customer 1 from Device 1 -> Device 2 with CEK rotation (Epoch 2)
a2 = vault.replace_device_and_reissue(p1, req2, reason='Device upgrade', rotate_cek=True)

print(json.dumps({
  'pub_b64': keys['public_key_b64'],
  'lic1_path': str(a1.license_path),
  'pack1_path': str(a1.pack_path),
  'partial_lic_path': str(a_partial.license_path),
  'partial_pack_path': str(a_partial.pack_path),
  'lic2_path': str(a2.license_path),
  'pack2_path': str(a2.pack_path),
}))
""".trimIndent()

      val rawOut = runAdminPython(pyDriver, tempVaultDir.absolutePath, req1Token, req2Token)
      val metaJson = rawOut.lines().last { it.trim().startsWith("{") }
      val meta = org.json.JSONObject(metaJson)
      val pubB64 = meta.getString("pub_b64")
      val lic1Text = File(meta.getString("lic1_path")).readText()
      val pack1File = File(meta.getString("pack1_path"))
      val lic2Text = File(meta.getString("lic2_path")).readText()
      val pack2File = File(meta.getString("pack2_path"))
      val partialLicText = File(meta.getString("partial_lic_path")).readText()
      val partialPackFile = File(meta.getString("partial_pack_path"))

      val initializer = DatabaseInitializer(context, database, settingsRepo)

      // 1) Wrong device attempt MUST be rejected
      val dev2Manager = DrmManager(context, database, initializer, settingsRepo, dev2Crypto, pubB64)
      try {
        dev2Manager.activateWithLicenseAndPack(lic1Text) { pack1File.inputStream().buffered() }
        fail("Expected Device 1 license to be rejected on Device 2")
      } catch (expected: Exception) {
        assertTrue(expected.message!!.contains("Device mismatch"))
      }

      // 2) Device 1 activates with Python-signed .entlic + AES-256-GCM .entpack
      val dev1Manager = DrmManager(context, database, initializer, settingsRepo, dev1Crypto, pubB64)
      val state1 = dev1Manager.activateWithLicenseAndPack(lic1Text) { pack1File.inputStream().buffered() }
      assertTrue(state1 is DrmGateState.Activated)
      val act1 = state1 as DrmGateState.Activated
      assertEquals(1, act1.license.licenseEpoch)
      assertEquals("ONE_TIME_LIFETIME", act1.license.purchaseType)
      assertTrue(act1.tamperReport.allCriticalPassed)
      assertEquals(1434, database.questionDao().getTotalCount())

      // Decrypt & verify protected PDF, Note, Past Paper, and PNG Diagram directly from DRM vault
      val (_, pdfBytes) = dev1Manager.decryptProtectedAssetBytes("pdf_ear_pool")
      assertTrue("Decrypted PDF header check", pdfBytes.copyOfRange(0, 5).toString(Charsets.US_ASCII) == "%PDF-")

      val (_, pngBytes) = dev1Manager.decryptProtectedAssetBytes("img_ear_tympanic")
      assertEquals(0x89.toByte(), pngBytes[0])
      assertEquals('P'.code.toByte(), pngBytes[1])

      val (_, noteBytes) = dev1Manager.decryptProtectedAssetBytes("note_ear_01")
      assertTrue(noteBytes.toString(Charsets.UTF_8).contains("Facial Nerve"))

      val (_, paperBytes) = dev1Manager.decryptProtectedAssetBytes("paper_ear_imdc")
      assertTrue(paperBytes.toString(Charsets.UTF_8).contains("IMDC"))

      // 3) Offline relaunch verification persists & passes live Keystore challenge
      val relaunched = dev1Manager.verifyStoredActivation()
      assertTrue(relaunched is DrmGateState.Activated)

      // 4) Tamper a protected encrypted blob on disk -> AES-256-GCM MUST fail!
      val targetEnc = File(context.filesDir, "drm/assets/img_ear_tympanic.enc")
      assertTrue(targetEnc.exists())
      val originalBlob = targetEnc.readBytes()
      val tamperedBlob = originalBlob.clone().also { it[it.size - 5] = (it[it.size - 5].toInt() xor 0xFF).toByte() }
      targetEnc.writeBytes(tamperedBlob)
      try {
        dev1Manager.decryptProtectedAssetBytes("img_ear_tympanic")
        fail("Tampered AES-256-GCM ciphertext must fail decryption!")
      } catch (_: Exception) {
        // Expected AEADBadTagException
      }
      targetEnc.writeBytes(originalBlob)

      // 5) Device Replacement -> Activate Device 2 with Epoch 2 rotated-CEK bundle & verify Epoch 1 rejection!
      dev1Manager.deactivateAndWipeLocalContent()
      val ds2 = PreferenceDataStoreFactory.create { File(context.filesDir, "drm_dev2_${UUID.randomUUID()}.preferences_pb") }
      val repo2 = SettingsRepository(ds2)
      EntDatabase.resetForTesting()
      val db2 = EntDatabase.buildForTesting(context, openHelperFactory = null, inMemory = true)
      val init2 = DatabaseInitializer(context, db2, repo2)
      val dev2Mgr = DrmManager(context, db2, init2, repo2, dev2Crypto, pubB64)

      val state2 = dev2Mgr.activateWithLicenseAndPack(lic2Text) { pack2File.inputStream().buffered() }
      assertTrue(state2 is DrmGateState.Activated)
      assertEquals(2, (state2 as DrmGateState.Activated).license.licenseEpoch)

      // Simulate Device 2 trying to apply a downgraded Epoch 1 license signed for Device 2 -> blocked if customer same
      val repLic1TamperEpoch = org.json.JSONObject(lic2Text).apply {
        val rawPayload = DrmLicenseVerifier.decodeBase64Flexible(getString("payload_b64")).toString(Charsets.UTF_8)
        // Note: modifying epoch breaks Ed25519 signature immediately too!
        val mod = rawPayload.replace("\"license_epoch\":2", "\"license_epoch\":1")
        put("payload_b64", Base64.getEncoder().encodeToString(mod.toByteArray()))
      }.toString()
      try {
        dev2Mgr.applyReplacementLicense(repLic1TamperEpoch)
        fail("Tampered/downgraded license must be rejected")
      } catch (_: Exception) {
        // Expected Ed25519 failure
      }

      // 6) Verify partial subject purchase (Ear-only) excludes Nose/Throat MCQs & PDFs
      EntDatabase.resetForTesting()
      val db3 = EntDatabase.buildForTesting(context, openHelperFactory = null, inMemory = true)
      val ds3 = PreferenceDataStoreFactory.create { File(context.filesDir, "drm_partial_${UUID.randomUUID()}.preferences_pb") }
      val repo3 = SettingsRepository(ds3)
      val init3 = DatabaseInitializer(context, db3, repo3)
      val devPartial = DrmManager(context, db3, init3, repo3, dev1Crypto, pubB64)
      val statePartial = devPartial.activateWithLicenseAndPack(partialLicText) { partialPackFile.inputStream().buffered() }
      assertTrue(statePartial is DrmGateState.Activated)
      assertEquals(437, db3.questionDao().getTotalCount())
      try {
        devPartial.decryptProtectedAssetBytes("pdf_nose_pool")
        fail("Ear-only license must not access Nose PDF")
      } catch (_: Exception) {
        // Expected
      }
      db3.close()
      db2.close()
    } finally {
      tempVaultDir.deleteRecursively()
    }
  }

  @Test
  fun manualQrAndJsonRequestApprovalRejectAndAirplaneModeActivation(): Unit = runBlocking {
    val devCrypto = JvmKeystoreTestDouble("Pixel 9 / Android 15", "ANDROID_QR_TEST")
    val initializer = DatabaseInitializer(context, database, settingsRepo)
    val mgr = DrmManager(context, database, initializer, settingsRepo, devCrypto)

    // 1. Student generates request containing requestId, productId, appVersion, contentPackageId & public keys
    val req = mgr.generateFreshActivationRequest(
      product = EntProductCatalog.COMPLETE,
      customerName = "Dr. Hina Malik",
      customerContact = "+92-300-1234567",
      paymentReference = "IBFT-9090",
      isReplacement = false,
    )
    assertTrue(req.requestId.startsWith("REQ-"))
    assertEquals("ENT-PREP-COMPLETE", req.productId)
    assertEquals("ENT-PACK-FULL-V1", req.contentPackageId)
    assertTrue(req.qrPayload.startsWith("ENTREQZ1:"))

    // 2. Render QR bitmap cleanly via ZXing and decode back to verify round-trip
    val reqQrBmp = QrCodeCodec.encodeQrBitmap(req.qrPayload, 420)
    val decodedReqQr = QrCodeCodec.decodeQrFromBitmap(reqQrBmp)
    assertEquals(req.qrPayload, decodedReqQr)

    // Write JSON file + pass QR payload to Python Admin Dashboard Inbox
    val reqJsonFile = File(context.cacheDir, "student_req_${UUID.randomUUID()}.json").apply {
      writeText(req.prettyJson, Charsets.UTF_8)
    }
    val rejectReq = mgr.generateFreshActivationRequest(
      product = EntProductCatalog.EAR_ONLY,
      customerName = "Unpaid User",
    )

    val tempVaultDir = File(context.cacheDir, "py_inbox_${UUID.randomUUID()}").apply { mkdirs() }
    try {
      val pyScript = """
import json, sys
from pathlib import Path
from admin_db import AdminVault

vroot = Path(sys.argv[1])
req_json_path = Path(sys.argv[2])
qr_decoded = sys.argv[3]
reject_token = sys.argv[4]

vault = AdminVault(db_path=vroot/'admin.db', vault_dir=vroot, exports_dir=vroot/'exports')
keys = vault.ensure_signing_keys(sync_android_kt=False)

# Verify JSON import and QR payload import both resolve to the same verified request
imp_json = vault.import_activation_request(req_json_path.read_text(encoding='utf-8'))
imp_qr = vault.import_activation_request(qr_decoded)
assert imp_json['request_id'] == imp_qr['request_id']
assert imp_json['product_id'] == 'ENT-PREP-COMPLETE'
assert imp_json['content_package_id'] == 'ENT-PACK-FULL-V1'

# Verify payment & approve -> exports .entlic + License QR PNG + .entbundle
vault.verify_request_payment(
    imp_json['request_id'],
    amount_paid='2500 PKR',
    payment_method='Bank Transfer',
    payment_reference='IBFT-9090-VERIFIED',
)
art = vault.approve_activation_request(imp_json['request_id'])

# Also test Reject workflow on second request
imp_bad = vault.import_activation_request(reject_token)
rej = vault.reject_activation_request(imp_bad['request_id'], 'Payment screenshot unverified')
assert rej['status'] == 'REJECTED'

print(json.dumps({
    'pub_b64': keys['public_key_b64'],
    'lic_path': str(art.license_path),
    'qr_path': str(art.qr_path),
    'pack_path': str(art.pack_path),
}))
""".trimIndent()

      val rawOut = runAdminPython(
        pyScript,
        tempVaultDir.absolutePath,
        reqJsonFile.absolutePath,
        decodedReqQr,
        rejectReq.compactToken,
      )
      val meta = org.json.JSONObject(rawOut.lines().last { it.trim().startsWith("{") })
      val pubB64 = meta.getString("pub_b64")
      val qrPngPath = meta.getString("qr_path")
      val packPath = meta.getString("pack_path")

      // 3. Student scans/imports Admin's License QR PNG image strictly offline
      val qrBmpFromAdmin = BitmapFactory.decodeFile(qrPngPath)
      val decodedLicenseToken = QrCodeCodec.decodeQrFromBitmap(qrBmpFromAdmin)
      assertTrue(decodedLicenseToken.startsWith("ENTLICZ1:"))

      // 4. Verify Ed25519 signature, unlock purchased 1,434 MCQs + Vault offline
      val offlineMgr = DrmManager(context, database, initializer, settingsRepo, devCrypto, pubB64)
      val prechecked = offlineMgr.verifyLicensePrecheck(decodedLicenseToken)
      assertEquals(req.requestId, prechecked.requestId)
      assertEquals("ENT-PREP-COMPLETE", prechecked.productId)

      val activated = offlineMgr.activateWithLicenseAndPack(decodedLicenseToken) {
        File(packPath).inputStream().buffered()
      }
      assertTrue(activated is DrmGateState.Activated)
      assertEquals(1434, database.questionDao().getTotalCount())
      assertTrue(offlineMgr.verifyStoredActivation() is DrmGateState.Activated)
    } finally {
      reqJsonFile.delete()
      tempVaultDir.deleteRecursively()
    }
  }

  @Test
  fun crossPlatformSixDigitOfflinePinActivationLockoutAndVaultDecryption(): Unit = runBlocking {
    val devCrypto = JvmKeystoreTestDouble("Samsung A55 / Android 14", "ANDROID_PIN_TEST")
    val identity = devCrypto.getOrCreateDeviceIdentity()
    val shortComplete = PinActivationCodec.formatShortRequestCode(
      deviceId = identity.deviceId,
      product = EntProductCatalog.COMPLETE,
      epoch = 1,
    )
    val shortEarOnly = PinActivationCodec.formatShortRequestCode(
      deviceId = identity.deviceId,
      product = EntProductCatalog.EAR_ONLY,
      epoch = 1,
    )

    // 1. Verify Python AdminVault generates the EXACT same 6-digit code as Android PinActivationCodec
    val tempVaultDir = File(context.cacheDir, "py_pin_vault_${UUID.randomUUID()}").apply { mkdirs() }
    try {
      val pyScript = """
import json, sys
from pathlib import Path
from admin_db import AdminVault

vroot = Path(sys.argv[1])
short_comp = sys.argv[2]
short_ear = sys.argv[3]
pin_secret = sys.argv[4]
vault_key = sys.argv[5]

vault = AdminVault(db_path=vroot/'admin.db', vault_dir=vroot, exports_dir=vroot/'exports')
(vroot / 'pin_config.json').write_text(json.dumps({
    'pin_hmac_secret_b64': pin_secret,
    'bundled_vault_key_b64': vault_key,
}), encoding='utf-8')

r_comp = vault.issue_pin_activation(short_comp, payment_reference='NP-445511', customer_name='Student Complete')
r_ear = vault.issue_pin_activation(short_ear, payment_reference='NP-445512', customer_name='Student Ear')
print(json.dumps({'pin_complete': r_comp['pin_code'], 'pin_ear': r_ear['pin_code']}))
""".trimIndent()

      val rawOut = runAdminPython(
        pyScript,
        tempVaultDir.absolutePath,
        shortComplete,
        shortEarOnly,
        PinVaultConfig.PIN_HMAC_SECRET_B64,
        PinVaultConfig.BUNDLED_VAULT_KEY_B64,
      )
      val pyMeta = org.json.JSONObject(rawOut.lines().last { it.trim().startsWith("{") })
      val pyPinComplete = pyMeta.getString("pin_complete")
      val pyPinEar = pyMeta.getString("pin_ear")

      assertEquals(
        PinActivationCodec.computePin(identity.deviceId, EntProductCatalog.COMPLETE, 1),
        pyPinComplete,
      )
      assertEquals(
        PinActivationCodec.computePin(identity.deviceId, EntProductCatalog.EAR_ONLY, 1),
        pyPinEar,
      )

      // 2. Partial subject activation (Ear-only PIN) unlocks 437 MCQs + blocks Nose PDF
      val initEar = DatabaseInitializer(context, database, settingsRepo)
      val mgrEar = DrmManager(context, database, initEar, settingsRepo, devCrypto)
      val earState = mgrEar.activateWithPinCode(
        pinCode = pyPinEar,
        product = EntProductCatalog.EAR_ONLY,
        epoch = 1,
        customerName = "Student Ear",
        paymentReference = "NP-445512",
      )
      assertTrue(earState is DrmGateState.Activated)
      assertEquals(437, database.questionDao().getTotalCount())
      val (earPdfAsset, earPdfBytes) = mgrEar.decryptProtectedAssetBytes("pdf_ear_pool")
      assertEquals("Ear", earPdfAsset.subject)
      assertTrue(earPdfBytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "%PDF")
      try {
        mgrEar.decryptProtectedAssetBytes("pdf_nose_pool")
        fail("Ear-only 6-digit PIN must not allow Nose PDF decryption")
      } catch (_: Exception) {
        // Expected
      }

      // 3. Cold-restart verification succeeds strictly offline via Keystore ECDSA + sealed CEK
      val mgrRestart = DrmManager(context, database, initEar, settingsRepo, devCrypto)
      val restartState = mgrRestart.verifyStoredActivation()
      assertTrue(restartState is DrmGateState.Activated)
      assertTrue(
        (restartState as DrmGateState.Activated).tamperReport.summaryMessage.contains("6-Digit Code"),
      )

      // 4. Complete activation on fresh DB unlocks 1,434 MCQs + verifies brute-force lockout after 5 wrong guesses
      EntDatabase.resetForTesting()
      val dbFull = EntDatabase.buildForTesting(context, openHelperFactory = null, inMemory = true)
      val dsFullFile = File(context.filesDir, "drm_pin_full_${UUID.randomUUID()}.preferences_pb")
      val repoFull = SettingsRepository(PreferenceDataStoreFactory.create { dsFullFile })
      val initFull = DatabaseInitializer(context, dbFull, repoFull)
      val mgrFull = DrmManager(context, dbFull, initFull, repoFull, devCrypto)

      val wrongPin = if (pyPinComplete == "000000") "000001" else "000000"
      for (attempt in 1..5) {
        try {
          mgrFull.activateWithPinCode(wrongPin, EntProductCatalog.COMPLETE, epoch = 1)
          fail("Wrong PIN must be rejected on attempt $attempt")
        } catch (err: Exception) {
          if (attempt == 5) {
            assertTrue("Expected cooldown message on 5th failed attempt", err.message!!.contains("Cooldown active"))
          }
        }
      }
      // During cooldown even the real PIN must wait until cooldown lifts
      try {
        mgrFull.activateWithPinCode(pyPinComplete, EntProductCatalog.COMPLETE, epoch = 1)
        fail("Cooldown must block rapid brute-force attempts")
      } catch (err: Exception) {
        assertTrue(err.message!!.contains("Cooldown") || err.message!!.contains("Wait"))
      }

      // After cooldown clears, valid 6-digit code unlocks all 1,434 MCQs & PDFs/Notes/Images
      repoFull.resetPinFailures()
      val fullState = mgrFull.activateWithPinCode(
        pinCode = pyPinComplete,
        product = EntProductCatalog.COMPLETE,
        epoch = 1,
        customerName = "Student Complete",
        paymentReference = "NP-445511",
      )
      assertTrue(fullState is DrmGateState.Activated)
      assertEquals(1434, dbFull.questionDao().getTotalCount())
      val (_, pdfBytes) = mgrFull.decryptProtectedAssetBytes("pdf_throat_pool")
      assertEquals("%PDF", pdfBytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
      val (_, imgBytes) = mgrFull.decryptProtectedAssetBytes("img_ear_tympanic")
      assertTrue(imgBytes.isNotEmpty())

      dbFull.close()
      dsFullFile.delete()
    } finally {
      tempVaultDir.deleteRecursively()
    }
  }
}
