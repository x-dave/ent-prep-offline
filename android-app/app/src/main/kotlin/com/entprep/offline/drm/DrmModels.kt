package com.entprep.offline.drm

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DeviceRequestEnvelope(
  val format: String = "ENTREQ_V1",
  @SerialName("payload_b64") val payloadB64: String,
  @SerialName("device_signature_b64") val deviceSignatureB64: String,
)

@Serializable
data class DeviceRequestPayload(
  @SerialName("request_id") val requestId: String = "",
  @SerialName("product_id") val productId: String = "ENT-PREP-COMPLETE",
  @SerialName("app_version") val appVersion: String = "1.0.0",
  @SerialName("content_package_id") val contentPackageId: String = "ENT-PACK-FULL-V1",
  @SerialName("device_id") val deviceId: String,
  @SerialName("device_label") val deviceLabel: String,
  @SerialName("package_name") val packageName: String,
  @SerialName("signing_pub_spki_b64") val signingPubSpkiB64: String,
  @SerialName("wrapping_pub_spki_b64") val wrappingPubSpkiB64: String,
  @SerialName("customer_name") val customerName: String = "",
  @SerialName("customer_contact") val customerContact: String = "",
  @SerialName("payment_reference") val paymentReference: String = "",
  @SerialName("is_replacement") val isReplacement: Boolean = false,
  val nonce: String,
  @SerialName("created_at_epoch_ms") val createdAtEpochMs: Long,
)

@Serializable
data class SignedLicenseEnvelope(
  val format: String = "ENTPREP_LIC_V1",
  @SerialName("payload_b64") val payloadB64: String,
  @SerialName("signature_b64") val signatureB64: String,
)

@Serializable
data class PinActivationEnvelope(
  val format: String = "ENTPREP_PIN_V1",
  @SerialName("payload_b64") val payloadB64: String,
  @SerialName("device_signature_b64") val deviceSignatureB64: String,
)

@Serializable
data class LicensePayload(
  @SerialName("schema_version") val schemaVersion: Int = 1,
  @SerialName("license_id") val licenseId: String,
  @SerialName("request_id") val requestId: String = "",
  @SerialName("product_id") val productId: String = "ENT-PREP-COMPLETE",
  @SerialName("app_version") val appVersion: String = "1.0.0",
  @SerialName("customer_id") val customerId: String,
  @SerialName("customer_name") val customerName: String,
  @SerialName("customer_email") val customerEmail: String = "",
  @SerialName("purchase_type") val purchaseType: String,
  @SerialName("payment_status") val paymentStatus: String,
  @SerialName("payment_reference") val paymentReference: String = "",
  @SerialName("purchased_subjects") val purchasedSubjects: List<String> = emptyList(),
  @SerialName("purchased_material_types") val purchasedMaterialTypes: List<String> = emptyList(),
  @SerialName("license_epoch") val licenseEpoch: Int = 1,
  @SerialName("issued_at_epoch_ms") val issuedAtEpochMs: Long,
  @SerialName("device_id") val deviceId: String,
  @SerialName("device_signing_pub_spki_b64") val deviceSigningPubSpkiB64: String,
  @SerialName("device_wrapping_pub_spki_b64") val deviceWrappingPubSpkiB64: String,
  @SerialName("cek_wrapped_b64") val cekWrappedB64: String,
  @SerialName("cek_sha256_b64") val cekSha256B64: String,
  @SerialName("content_pack_id") val contentPackId: String,
)

@Serializable
data class ContentPackManifest(
  val format: String = "ENTPACK_V1",
  @SerialName("pack_id") val packId: String,
  @SerialName("customer_id") val customerId: String,
  @SerialName("customer_name") val customerName: String,
  @SerialName("created_at_epoch_ms") val createdAtEpochMs: Long,
  @SerialName("entitled_subjects") val entitledSubjects: List<String> = emptyList(),
  @SerialName("entitled_material_types") val entitledMaterialTypes: List<String> = emptyList(),
  val assets: List<ContentAssetEntry> = emptyList(),
)

@Serializable
data class ContentAssetEntry(
  @SerialName("asset_id") val assetId: String,
  @SerialName("asset_type") val assetType: String, // mcqs, pdfs, notes, past_papers, images
  val subject: String,
  val title: String,
  @SerialName("mime_type") val mimeType: String,
  @SerialName("enc_file") val encFile: String,
  @SerialName("plaintext_size") val plaintextSize: Long,
  @SerialName("plaintext_sha256") val plaintextSha256: String,
  @SerialName("item_count") val itemCount: Int = 1,
)

@Serializable
data class SealedBlob(
  @SerialName("iv_b64") val ivB64: String,
  @SerialName("ciphertext_b64") val ciphertextB64: String,
)

data class DeviceIdentityInfo(
  val deviceId: String,
  val deviceLabel: String,
  val packageName: String,
  val appVersion: String = "1.0.0",
  val signingPubSpkiB64: String,
  val wrappingPubSpkiB64: String,
  val isHardwareBacked: Boolean,
)

enum class EntProductCatalog(
  val productId: String,
  val contentPackageId: String,
  val displayName: String,
  val subjects: List<String>,
) {
  COMPLETE(
    productId = "ENT-PREP-COMPLETE",
    contentPackageId = "ENT-PACK-FULL-V1",
    displayName = "Complete ENT Bank (Ear + Nose + Throat • 1,434 MCQs)",
    subjects = listOf("Ear", "Nose", "Throat"),
  ),
  EAR_ONLY(
    productId = "ENT-PREP-EAR",
    contentPackageId = "ENT-PACK-EAR-V1",
    displayName = "Ear / Otology Module (437 MCQs + Vault)",
    subjects = listOf("Ear"),
  ),
  NOSE_ONLY(
    productId = "ENT-PREP-NOSE",
    contentPackageId = "ENT-PACK-NOSE-V1",
    displayName = "Nose / Rhinology Module (382 MCQs + Vault)",
    subjects = listOf("Nose"),
  ),
  THROAT_ONLY(
    productId = "ENT-PREP-THROAT",
    contentPackageId = "ENT-PACK-THROAT-V1",
    displayName = "Throat / Laryngology Module (615 MCQs + Vault)",
    subjects = listOf("Throat"),
  ),
}

data class GeneratedActivationRequest(
  val requestId: String,
  val productId: String,
  val appVersion: String,
  val contentPackageId: String,
  val deviceId: String,
  val prettyJson: String,
  val compactToken: String,
  val qrPayload: String,
)

data class TamperCheckReport(
  val signatureValid: Boolean,
  val deviceBindingValid: Boolean,
  val keystoreChallengePassed: Boolean,
  val rollbackCheckPassed: Boolean,
  val sqlCipherFileEncrypted: Boolean,
  val debuggerConnected: Boolean,
  val apkSigningCertSha256: String,
  val summaryMessage: String,
) {
  val allCriticalPassed: Boolean
    get() = signatureValid && deviceBindingValid && keystoreChallengePassed && rollbackCheckPassed
}

sealed class DrmGateState {
  data object Loading : DrmGateState()
  data class Locked(
    val identity: DeviceIdentityInfo,
    val requestToken: String,
    val initialRequest: GeneratedActivationRequest? = null,
    val errorReason: String? = null,
  ) : DrmGateState()

  data class Activated(
    val license: LicensePayload,
    val manifest: ContentPackManifest?,
    val identity: DeviceIdentityInfo,
    val tamperReport: TamperCheckReport,
    val activatedAtMs: Long,
  ) : DrmGateState()
}

@Serializable
data class ProtectedNoteSection(
  val heading: String,
  val body: String,
)

@Serializable
data class ProtectedNoteDoc(
  @SerialName("note_id") val noteId: String,
  val subject: String,
  val chapter: String,
  val title: String,
  val summary: String,
  val sections: List<ProtectedNoteSection> = emptyList(),
)

@Serializable
data class ProtectedPastPaperItem(
  val number: Int,
  @SerialName("question_id") val questionId: String,
  val chapter: String,
  val stem: String,
  val options: List<String>,
  @SerialName("correct_indices") val correctIndices: List<Int>,
  @SerialName("answer_label") val answerLabel: String,
  val explanation: String,
)

@Serializable
data class ProtectedPastPaperDoc(
  @SerialName("paper_id") val paperId: String,
  val subject: String,
  @SerialName("exam_tag") val examTag: String,
  val title: String,
  @SerialName("recommended_minutes") val recommendedMinutes: Int = 30,
  @SerialName("question_ids") val questionIds: List<String> = emptyList(),
  val items: List<ProtectedPastPaperItem> = emptyList(),
)
