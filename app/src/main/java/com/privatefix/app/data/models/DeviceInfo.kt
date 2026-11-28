package com.privatefix.app.data.models

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val deviceName: String?,
    val androidVersion: String,
    val sdkInt: Int,
    val totalRamBytes: Long? = null,
    val availableRamBytes: Long? = null,
    val thresholdBytes: Long? = null,
    val lowMemory: Boolean? = null,
    val processorCount: Int? = null,
)
