package com.entprep.offline.drm

import java.security.MessageDigest
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 100% offline 6-digit challenge-response PIN generator/verifier matching `admin-tool/drm_crypto.py`.
 * Uses PBKDF2-HMAC-SHA256 + RFC 4226 dynamic truncation bound to device prefix, product tier & epoch.
 */
object PinActivationCodec {
  private fun productShortTag(product: EntProductCatalog): String = when (product) {
    EntProductCatalog.COMPLETE -> "C"
    EntProductCatalog.EAR_ONLY -> "E"
    EntProductCatalog.NOSE_ONLY -> "N"
    EntProductCatalog.THROAT_ONLY -> "T"
  }

  fun normalizeDeviceShort(deviceIdOrShort: String): String {
    var cleaned = deviceIdOrShort.trim().uppercase(Locale.US).filter { it in '0'..'9' || it in 'A'..'Z' }
    if (cleaned.startsWith("ENT")) {
      cleaned = cleaned.removePrefix("ENT")
    }
    require(cleaned.length >= 8 && cleaned.take(8).all { it in '0'..'9' || it in 'A'..'F' }) {
      "Device reference must begin with at least 8 hexadecimal characters."
    }
    return cleaned.take(8)
  }

  fun formatShortRequestCode(
    deviceId: String,
    product: EntProductCatalog = EntProductCatalog.COMPLETE,
    epoch: Int = 1,
  ): String {
    val devShort = normalizeDeviceShort(deviceId)
    val ep = epoch.coerceAtLeast(1)
    val tag = productShortTag(product)
    val chk = MessageDigest.getInstance("SHA-256")
      .digest("CHK|$devShort|${product.productId}|$ep".toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02X".format(it) }
      .take(2)
    return "ENT-${devShort.substring(0, 4)}-${devShort.substring(4, 8)}-$tag$ep-$chk"
  }

  fun computePin(
    deviceIdOrShort: String,
    product: EntProductCatalog = EntProductCatalog.COMPLETE,
    epoch: Int = 1,
    pinHmacSecretB64: String = PinVaultConfig.PIN_HMAC_SECRET_B64,
    iterations: Int = PinVaultConfig.PIN_PBKDF2_ITERATIONS,
  ): String {
    val devShort = normalizeDeviceShort(deviceIdOrShort)
    val ep = epoch.coerceAtLeast(1)
    val salt = "ENTPREP-PIN-V1|$devShort|${product.productId}|$ep".toByteArray(Charsets.UTF_8)
    val spec = PBEKeySpec(pinHmacSecretB64.trim().toCharArray(), salt, iterations, 256)
    val dk = try {
      SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
      spec.clearPassword()
    }
    val offset = dk[dk.lastIndex].toInt() and 0x0F
    val binary = ((dk[offset].toInt() and 0x7F) shl 24) or
      ((dk[offset + 1].toInt() and 0xFF) shl 16) or
      ((dk[offset + 2].toInt() and 0xFF) shl 8) or
      (dk[offset + 3].toInt() and 0xFF)
    return String.format(Locale.US, "%06d", binary % 1_000_000)
  }

  fun verifyPinConstantTime(enteredPin: String, expectedPin: String): Boolean {
    val clean = enteredPin.trim()
    if (clean.length != 6 || !clean.all { it.isDigit() }) return false
    return MessageDigest.isEqual(
      clean.toByteArray(Charsets.UTF_8),
      expectedPin.trim().toByteArray(Charsets.UTF_8),
    )
  }
}
