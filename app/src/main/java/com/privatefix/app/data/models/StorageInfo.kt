package com.privatefix.app.data.models

data class StorageInfo(
    val internal: VolumeSpace?,
    val externalVolumes: List<ExternalVolume>,
)

data class VolumeSpace(
    val totalBytes: Long,
    val availableBytes: Long,
) {
    val usedBytes: Long
        get() = (totalBytes - availableBytes).coerceAtLeast(0L)

    val availableFraction: Float
        get() = if (totalBytes > 0L) availableBytes.toFloat() / totalBytes else 0f
}

data class ExternalVolume(
    val label: String,
    val space: VolumeSpace,
)
