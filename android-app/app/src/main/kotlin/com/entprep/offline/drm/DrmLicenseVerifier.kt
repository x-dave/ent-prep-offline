package com.entprep.offline.drm

import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object DrmLicenseVerifier {
  private val json = Json { ignoreUnknownKeys = true }

  fun decodeBase64Flexible(raw: String): ByteArray {
    val cleaned = raw.trim().replace("\\s+".toRegex(), "")
    return if ('-' in cleaned || '_' in cleaned) {
      val pad = (4 - (cleaned.length % 4)) % 4
      Base64.getUrlDecoder().decode(cleaned + "=".repeat(pad))
    } else {
      val pad = (4 - (cleaned.length % 4)) % 4
      Base64.getDecoder().decode(cleaned + "=".repeat(pad))
    }
  }

  /**
   * Parses either JSON `.entlic` or compact `ENTLIC1:...` string and verifies the Ed25519
   * signature using ONLY the embedded Ed25519 public verification key.
   */
  fun verifyAndParseLicense(
    rawLicenseText: String,
    publicKeyRawB64: String = DrmPublicKeyConfig.ED25519_PUBLIC_KEY_RAW_B64,
  ): LicensePayload {
    val trimmed = rawLicenseText.trim()
    val jsonText = when {
      trimmed.startsWith(QrCodeCodec.PREFIX_LIC_ZLIB) ->
        QrCodeCodec.decompressQrPayload(trimmed.removePrefix(QrCodeCodec.PREFIX_LIC_ZLIB))
      trimmed.startsWith("ENTLIC1:") ->
        String(decodeBase64Flexible(trimmed.removePrefix("ENTLIC1:")), Charsets.UTF_8)
      else -> trimmed
    }

    val envelope = json.decodeFromString(SignedLicenseEnvelope.serializer(), jsonText)
    require(envelope.format == "ENTPREP_LIC_V1") {
      "Unsupported license envelope format: ${envelope.format}"
    }

    val payloadBytes = decodeBase64Flexible(envelope.payloadB64)
    val signatureBytes = decodeBase64Flexible(envelope.signatureB64)
    val pubRaw = decodeBase64Flexible(publicKeyRawB64)

    require(pubRaw.size == 32) { "Invalid Ed25519 public key length: ${pubRaw.size}" }
    require(signatureBytes.size == 64) { "Invalid Ed25519 signature length: ${signatureBytes.size}" }

    val verifier = Ed25519Signer().apply {
      init(false, Ed25519PublicKeyParameters(pubRaw, 0))
      update(payloadBytes, 0, payloadBytes.size)
    }
    require(verifier.verifySignature(signatureBytes)) {
      "Ed25519 license signature verification FAILED. License may be tampered or forged."
    }

    val payload = json.decodeFromString(LicensePayload.serializer(), String(payloadBytes, Charsets.UTF_8))
    require(payload.purchaseType == "ONE_TIME_LIFETIME") {
      "Unsupported license model: ${payload.purchaseType} (expected ONE_TIME_LIFETIME)"
    }
    require(payload.paymentStatus == "VERIFIED") {
      "License payment status is not verified (${payload.paymentStatus})"
    }
    return payload
  }

  /**
   * Verifies a locally stored 6-digit activation record signed by THIS device's Keystore EC P-256 keypair.
   */
  fun verifyPinActivationRecord(
    rawRecordJson: String,
    identity: DeviceIdentityInfo,
  ): LicensePayload {
    val envelope = json.decodeFromString(PinActivationEnvelope.serializer(), rawRecordJson.trim())
    require(envelope.format == "ENTPREP_PIN_V1") {
      "Unsupported PIN activation record format: ${envelope.format}"
    }
    val payloadBytes = decodeBase64Flexible(envelope.payloadB64)
    val sigBytes = decodeBase64Flexible(envelope.deviceSignatureB64)
    val pubBytes = decodeBase64Flexible(identity.signingPubSpkiB64)
    val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
    val sigOk = Signature.getInstance("SHA256withECDSA").run {
      initVerify(pubKey)
      update(payloadBytes)
      verify(sigBytes)
    }
    require(sigOk) {
      "Device Keystore signature verification FAILED for stored 6-digit activation."
    }
    val payload = json.decodeFromString(LicensePayload.serializer(), String(payloadBytes, Charsets.UTF_8))
    require(payload.purchaseType == "ONE_TIME_LIFETIME" && payload.paymentStatus == "VERIFIED") {
      "Invalid stored PIN license state."
    }
    return payload
  }

  /**
   * Verifies a live challenge signature produced by the local device's EC P-256 Keystore keypair
   * against the device public key embedded inside the signed license.
   */
  fun verifyLiveDeviceChallenge(
    crypto: DeviceCryptoProvider,
    expectedSigningPubSpkiB64: String,
  ): Boolean {
    return runCatching {
      val challenge = "ENTPREP_CHALLENGE|${System.nanoTime()}".toByteArray(Charsets.UTF_8)
      val sig = crypto.signWithDeviceIdentityKey(challenge)
      val pubBytes = decodeBase64Flexible(expectedSigningPubSpkiB64)
      val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
      Signature.getInstance("SHA256withECDSA").run {
        initVerify(pubKey)
        update(challenge)
        verify(sig)
      }
    }.getOrDefault(false)
  }

  /**
   * Decrypts an AES-256-GCM asset blob `[12-byte IV || ciphertext+16-byte tag]` using the customer's
   * unique 256-bit CEK and verifies both AAD authentication and plaintext SHA-256 integrity.
   */
  fun decryptAndVerifyAsset(
    cek: ByteArray,
    encryptedBlob: ByteArray,
    customerId: String,
    packId: String,
    asset: ContentAssetEntry,
  ): ByteArray {
    require(cek.size == 32) { "Invalid AES-256 CEK length: ${cek.size}" }
    require(encryptedBlob.size > 28) { "Corrupt encrypted asset blob: ${asset.assetId}" }

    val nonce = encryptedBlob.copyOfRange(0, 12)
    val ciphertext = encryptedBlob.copyOfRange(12, encryptedBlob.size)
    val aad = "$customerId|$packId|${asset.assetId}|${asset.assetType}|${asset.plaintextSha256}"
      .toByteArray(Charsets.UTF_8)

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, nonce))
    cipher.updateAAD(aad)
    val plaintext = cipher.doFinal(ciphertext)

    val shaHex = MessageDigest.getInstance("SHA-256").digest(plaintext)
      .joinToString("") { "%02x".format(it) }
    require(shaHex == asset.plaintextSha256) {
      "Content integrity digest mismatch for ${asset.assetId}"
    }
    return plaintext
  }
}
