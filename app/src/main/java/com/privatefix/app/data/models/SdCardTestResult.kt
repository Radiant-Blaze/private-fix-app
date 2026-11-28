package com.privatefix.app.data.models

data class SdCardTestResult(
    val label: String,
    val totalBytes: Long,
    val availableBytes: Long,
    val writeMegabytesPerSecond: Double?,
    val readMegabytesPerSecond: Double?,
    val verified: Boolean,
    val error: String?,
)
