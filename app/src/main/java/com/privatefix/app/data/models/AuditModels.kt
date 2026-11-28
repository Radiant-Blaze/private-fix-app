package com.privatefix.app.data.models

data class AuditSnapshot(
    val collectedAtMillis: Long,
    val battery: BatteryInfo?,
    val thermal: ThermalInfo?,
    val storage: StorageInfo?,
    val device: DeviceInfo?,
    val security: SecuritySnapshot?,
    val network: NetworkSnapshot?,
    val apps: List<AppInventoryItem>,
    val sensors: List<SensorInfo>,
    val deviceMonitor: DeviceMonitorSnapshot?,
    val media: MediaSnapshot?,
    val sdCardTests: List<SdCardTestResult>,
)

data class SecuritySnapshot(
    val adbEnabled: Boolean?,
    val developerOptionsEnabled: Boolean?,
    val accessibilityServices: List<String>,
    val notificationListeners: List<String>,
    val deviceAdminPackages: List<String>,
    val overlayRequesterPackages: List<String>,
    val vpnActive: Boolean,
    val securityPatch: String?,
    val patchAgeDays: Long?,
    val userCertificatesNote: String,
    val playProtectNote: String,
)

data class NetworkSnapshot(
    val connected: Boolean,
    val validated: Boolean?,
    val transports: List<String>,
    val metered: Boolean?,
    val vpnActive: Boolean,
    val dnsServers: List<String>,
    val privateDnsActive: Boolean?,
    val privateDnsHost: String?,
    val proxy: String?,
    val interfaceName: String?,
)

data class AppInventoryItem(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val isSystem: Boolean,
    val isEnabled: Boolean,
    val targetSdk: Int,
    val installer: String?,
    val signingSha256: String?,
    val sensitivePermissions: List<String>,
    val hasAccessibility: Boolean,
    val hasNotificationListener: Boolean,
    val requestsOverlay: Boolean,
    val isDeviceAdmin: Boolean,
    val isDebuggable: Boolean = false,
    val allowsBackup: Boolean? = null,
    val usesCleartextTraffic: Boolean? = null,
    val grantedSensitivePermissions: Int = 0,
)

data class SensorInfo(
    val name: String,
    val vendor: String,
    val type: Int,
    val stringType: String,
    val version: Int,
    val resolution: Float,
    val maximumRange: Float,
    val powerMilliAmps: Float,
    val minDelayMicros: Int,
    val isWakeUp: Boolean,
)

data class DeviceMonitorSnapshot(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val lowMemory: Boolean,
    val lowRamDevice: Boolean,
    val thresholdBytes: Long,
    val processors: Int,
    val abis: List<String>,
    val hardware: String,
    val board: String,
    val storage: StorageInfo?,
    val thermal: ThermalInfo?,
    val collectedAtMillis: Long = 0L,
    val appPssBytes: Long? = null,
    val appJavaHeapBytes: Long? = null,
    val appNativeHeapBytes: Long? = null,
)

data class MediaSnapshot(
    val providerPackage: String?,
    val providerVersion: String?,
    val providerEnabled: Boolean?,
    val externalStorageState: String,
    val mediaStoreAccessNote: String,
    val adbCommands: List<String>,
)
