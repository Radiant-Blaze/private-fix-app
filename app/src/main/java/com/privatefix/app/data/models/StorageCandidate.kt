package com.privatefix.app.data.models

data class StorageCandidate(
    val uriString: String,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val reasons: List<CandidateReason>,
    val safety: StorageSafety = StorageSafety.REVIEW,
)

enum class CandidateReason {
    TEMP_FILE,
    INCOMPLETE_DOWNLOAD,
    ZERO_BYTE,
    LARGE_FILE,
    DUPLICATE_CANDIDATE,
    MIHON_MANAGED,
    OLD_FILE,
    WHATSAPP_MEDIA,
    TELEGRAM_MEDIA,
    PERSONAL_MEDIA,
}

/** SAFE is limited to clearly temporary/incomplete artifacts; everything else requires review. */
enum class StorageSafety {
    SAFE,
    REVIEW,
}
