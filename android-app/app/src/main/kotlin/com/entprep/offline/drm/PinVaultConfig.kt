package com.entprep.offline.drm

/**
 * Configuration for 100% offline 6-digit activation code + bundled AES-256-GCM study vault.
 * Distinct from the admin-only Ed25519 private signing key (which NEVER ships inside the APK).
 * Config SHA-256 Fingerprint: 9AC192DBFFCD
 */
object PinVaultConfig {
  const val PIN_HMAC_SECRET_B64: String =
    "LfXn42Lxq2lVOHbb+DHUJwUHDdGWncR7tQcHQrx1bmM="
  const val BUNDLED_VAULT_KEY_B64: String =
    "SadwAzuXCqfNGsmmey8C6NMC1OVgxfdWGZ4u3V2LomU="
  const val BUNDLED_CUSTOMER_ID: String = "BUNDLED-VAULT-V1"
  const val BUNDLED_PACK_ID: String = "ENT-BUNDLED-PACK-V1"
  const val BUNDLED_VAULT_ASSET_PATH: String = "drm/bundled_vault.bin"
  const val PIN_PBKDF2_ITERATIONS: Int = 65536
  const val PIN_CONFIG_FINGERPRINT: String = "9AC192DBFFCD"
}
