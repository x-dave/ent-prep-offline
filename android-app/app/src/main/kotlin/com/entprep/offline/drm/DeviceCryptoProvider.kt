package com.entprep.offline.drm

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import kotlinx.serialization.json.Json
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

interface DeviceCryptoProvider {
  fun getOrCreateDeviceIdentity(): DeviceIdentityInfo
  fun signWithDeviceIdentityKey(data: ByteArray): ByteArray
  fun unwrapCekWithDeviceKey(wrappedCek: ByteArray): ByteArray
  fun sealSecretLocally(plaintext: ByteArray): SealedBlob
  fun unsealSecretLocally(blob: SealedBlob): ByteArray

  fun generateActivationRequest(
    product: EntProductCatalog = EntProductCatalog.COMPLETE,
    customerName: String = "",
    customerContact: String = "",
    paymentReference: String = "",
    isReplacement: Boolean = false,
  ): GeneratedActivationRequest {
    val identity = getOrCreateDeviceIdentity()
    val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val nonceHex = nonceBytes.joinToString("") { "%02x".format(it) }
    val dateCompact = LocalDate.now().toString().replace("-", "")
    val requestId = "REQ-$dateCompact-${UUID.randomUUID().toString().take(8).uppercase()}"

    val payload = DeviceRequestPayload(
      requestId = requestId,
      productId = product.productId,
      appVersion = identity.appVersion,
      contentPackageId = product.contentPackageId,
      deviceId = identity.deviceId,
      deviceLabel = identity.deviceLabel,
      packageName = identity.packageName,
      signingPubSpkiB64 = identity.signingPubSpkiB64,
      wrappingPubSpkiB64 = identity.wrappingPubSpkiB64,
      customerName = customerName.trim(),
      customerContact = customerContact.trim(),
      paymentReference = paymentReference.trim(),
      isReplacement = isReplacement,
      nonce = nonceHex,
      createdAtEpochMs = System.currentTimeMillis(),
    )
    val compactJsonCodec = Json { encodeDefaults = true }
    val prettyJsonCodec = Json {
      encodeDefaults = true
      prettyPrint = true
    }
    val payloadBytes = compactJsonCodec.encodeToString(DeviceRequestPayload.serializer(), payload)
      .toByteArray(Charsets.UTF_8)
    val signatureBytes = signWithDeviceIdentityKey(payloadBytes)
    val envelope = DeviceRequestEnvelope(
      format = "ENTREQ_V1",
      payloadB64 = Base64.getEncoder().encodeToString(payloadBytes),
      deviceSignatureB64 = Base64.getEncoder().encodeToString(signatureBytes),
    )
    val compactEnvelope = compactJsonCodec.encodeToString(DeviceRequestEnvelope.serializer(), envelope)
    val prettyEnvelope = prettyJsonCodec.encodeToString(DeviceRequestEnvelope.serializer(), envelope)
    val compactToken = "ENTREQ1:" + Base64.getUrlEncoder().withoutPadding()
      .encodeToString(compactEnvelope.toByteArray(Charsets.UTF_8))
    val qrPayload = QrCodeCodec.compressForQr(QrCodeCodec.PREFIX_REQ_ZLIB, compactEnvelope)
    return GeneratedActivationRequest(
      requestId = requestId,
      productId = product.productId,
      appVersion = identity.appVersion,
      contentPackageId = product.contentPackageId,
      deviceId = identity.deviceId,
      prettyJson = prettyEnvelope,
      compactToken = compactToken,
      qrPayload = qrPayload,
    )
  }

  fun buildSignedActivationRequest(): Pair<String, String> {
    val req = generateActivationRequest()
    return req.prettyJson to req.compactToken
  }
}

/**
 * Hardware-backed Android Keystore implementation binding:
 * 1) ECDSA P-256 device identity keypair (`entprep_device_identity_ec`)
 * 2) RSA-2048 OAEP key-wrapping keypair (`entprep_device_wrapping_rsa`)
 * 3) AES-256-GCM local vault seal key (`entprep_local_vault_aes`)
 */
class AndroidKeystoreCryptoProvider(private val context: Context) : DeviceCryptoProvider {
  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val ALIAS_EC_SIGNING = "entprep_device_identity_ec"
    private const val ALIAS_RSA_WRAPPING = "entprep_device_wrapping_rsa"
    private const val ALIAS_AES_VAULT = "entprep_local_vault_aes"

    private val OAEP_SPEC = OAEPParameterSpec(
      "SHA-256",
      "MGF1",
      MGF1ParameterSpec.SHA1,
      PSource.PSpecified.DEFAULT,
    )
  }

  private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

  private fun ensureEcSigningKey(): KeyStore.PrivateKeyEntry {
    val ks = keyStore()
    if (ks.containsAlias(ALIAS_EC_SIGNING)) {
      val entry = ks.getEntry(ALIAS_EC_SIGNING, null) as? KeyStore.PrivateKeyEntry
      if (entry != null) return entry
    }
    val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      ALIAS_EC_SIGNING,
      KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
    )
      .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
      .setDigests(KeyProperties.DIGEST_SHA256)
      .build()
    kpg.initialize(spec)
    kpg.generateKeyPair()
    return keyStore().getEntry(ALIAS_EC_SIGNING, null) as KeyStore.PrivateKeyEntry
  }

  private fun ensureRsaWrappingKey(): KeyStore.PrivateKeyEntry {
    val ks = keyStore()
    if (ks.containsAlias(ALIAS_RSA_WRAPPING)) {
      val entry = ks.getEntry(ALIAS_RSA_WRAPPING, null) as? KeyStore.PrivateKeyEntry
      if (entry != null) return entry
    }
    val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      ALIAS_RSA_WRAPPING,
      KeyProperties.PURPOSE_DECRYPT or KeyProperties.PURPOSE_ENCRYPT,
    )
      .setKeySize(2048)
      .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
      .build()
    kpg.initialize(spec)
    kpg.generateKeyPair()
    return keyStore().getEntry(ALIAS_RSA_WRAPPING, null) as KeyStore.PrivateKeyEntry
  }

  private fun ensureAesVaultKey(): SecretKey {
    val ks = keyStore()
    if (ks.containsAlias(ALIAS_AES_VAULT)) {
      val entry = ks.getEntry(ALIAS_AES_VAULT, null) as? KeyStore.SecretKeyEntry
      if (entry != null) return entry.secretKey
    }
    val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      ALIAS_AES_VAULT,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setKeySize(256)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .build()
    kg.init(spec)
    return kg.generateKey()
  }

  @SuppressLint("HardwareIds")
  override fun getOrCreateDeviceIdentity(): DeviceIdentityInfo {
    val ecEntry = ensureEcSigningKey()
    val rsaEntry = ensureRsaWrappingKey()
    ensureAesVaultKey()

    val signingSpki = ecEntry.certificate.publicKey.encoded
    val wrappingSpki = rsaEntry.certificate.publicKey.encoded

    val androidId = runCatching {
      Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
    }.getOrNull().orEmpty()

    val fingerprintInput = "${androidId}|${context.packageName}|".toByteArray(Charsets.UTF_8) + signingSpki
    val digest = MessageDigest.getInstance("SHA-256").digest(fingerprintInput)
    val deviceId = digest.take(16).joinToString("") { "%02x".format(it) }.uppercase()

    val hwBacked = runCatching {
      val kf = KeyFactory.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
      val keyInfo = kf.getKeySpec(ecEntry.privateKey, KeyInfo::class.java)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
          keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
      } else {
        @Suppress("DEPRECATION")
        keyInfo.isInsideSecureHardware
      }
    }.getOrDefault(false)

    val label = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})".trim()
    @Suppress("DEPRECATION")
    val appVer = runCatching {
      context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0.0" }
    return DeviceIdentityInfo(
      deviceId = deviceId,
      deviceLabel = label,
      packageName = context.packageName,
      appVersion = appVer,
      signingPubSpkiB64 = Base64.getEncoder().encodeToString(signingSpki),
      wrappingPubSpkiB64 = Base64.getEncoder().encodeToString(wrappingSpki),
      isHardwareBacked = hwBacked,
    )
  }

  override fun signWithDeviceIdentityKey(data: ByteArray): ByteArray {
    val entry = ensureEcSigningKey()
    return Signature.getInstance("SHA256withECDSA").run {
      initSign(entry.privateKey)
      update(data)
      sign()
    }
  }

  override fun unwrapCekWithDeviceKey(wrappedCek: ByteArray): ByteArray {
    val entry = ensureRsaWrappingKey()
    val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
    cipher.init(Cipher.DECRYPT_MODE, entry.privateKey, OAEP_SPEC)
    return cipher.doFinal(wrappedCek)
  }

  override fun sealSecretLocally(plaintext: ByteArray): SealedBlob {
    val masterKey = ensureAesVaultKey()
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, masterKey)
    val ct = cipher.doFinal(plaintext)
    return SealedBlob(
      ivB64 = Base64.getEncoder().encodeToString(cipher.iv),
      ciphertextB64 = Base64.getEncoder().encodeToString(ct),
    )
  }

  override fun unsealSecretLocally(blob: SealedBlob): ByteArray {
    val masterKey = ensureAesVaultKey()
    val iv = Base64.getDecoder().decode(blob.ivB64)
    val ct = Base64.getDecoder().decode(blob.ciphertextB64)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
    return cipher.doFinal(ct)
  }
}
