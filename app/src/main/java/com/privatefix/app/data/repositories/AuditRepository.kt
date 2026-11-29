package com.privatefix.app.data.repositories

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.provider.Settings
import com.privatefix.app.data.models.AppInventoryItem
import com.privatefix.app.data.models.AuditSnapshot
import com.privatefix.app.data.models.DeviceMonitorSnapshot
import com.privatefix.app.data.models.MediaSnapshot
import com.privatefix.app.data.models.NetworkSnapshot
import com.privatefix.app.data.models.SecuritySnapshot
import com.privatefix.app.data.models.SdCardTestResult
import com.privatefix.app.data.models.SensorInfo
import com.privatefix.app.domain.SdCardTester
import com.privatefix.app.domain.diagnostics.StorageIoBenchmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

class AuditRepository(private val context: Context) {

    private val packageManager = context.packageManager
    private val batteryRepository = BatteryRepository(context)
    private val thermalRepository = ThermalRepository(context)
    private val storageRepository = StorageRepository(context)
    private val deviceInfoRepository = DeviceInfoRepository(context)
    private val sdCardTester = SdCardTester(context)

    suspend fun collect(): AuditSnapshot = withContext(Dispatchers.IO) {
        val accessibility = accessibilityPackages()
        val notificationListeners = notificationListenerPackages()
        val deviceAdmins = deviceAdminPackages()
        val apps = installedApps(accessibility, notificationListeners, deviceAdmins)
        val network = networkSnapshot()
        val security = securitySnapshot(network, apps)
        val storage = storageRepository.readStorageInfo()
        val thermal = thermalRepository.readThermalInfo()

        AuditSnapshot(
            collectedAtMillis = System.currentTimeMillis(),
            battery = batteryRepository.readBatteryInfo(),
            thermal = thermal,
            storage = storage,
            device = deviceInfoRepository.readDeviceInfo(),
            security = security,
            network = network,
            apps = apps,
            sensors = sensorInventory(),
            deviceMonitor = deviceMonitorSnapshot(storage, thermal),
            media = mediaSnapshot(),
            sdCardTests = sdCardTester.test(),
        )
    }

    /**
     * Reads only the installed-app inventory. Privacy Watch uses this instead of
     * [collect] so a refresh needs no special access and does not run storage or
     * sensor work.
     */
    suspend fun collectAppInventory(): List<AppInventoryItem> = withContext(Dispatchers.IO) {
        val accessibility = accessibilityPackages()
        val notificationListeners = notificationListenerPackages()
        val deviceAdmins = deviceAdminPackages()
        installedApps(accessibility, notificationListeners, deviceAdmins)
    }

    private fun accessibilityPackages(): List<String> = runCatching {
        Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        )
            ?.split(':')
            ?.filter { it.isNotBlank() }
            ?.map { it.substringBefore('/') }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }.getOrDefault(emptyList())

    private fun notificationListenerPackages(): List<String> = runCatching {
        Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        )
            ?.split(':')
            ?.filter { it.isNotBlank() }
            ?.map { it.substringBefore('/') }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }.getOrDefault(emptyList())

    private fun deviceAdminPackages(): List<String> = runCatching {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        dpm?.activeAdmins?.map { it.packageName }?.distinct()?.sorted().orEmpty()
    }.getOrDefault(emptyList())

    private fun installedApps(
        accessibility: List<String>,
        notificationListeners: List<String>,
        deviceAdmins: List<String>,
    ): List<AppInventoryItem> {
        val flags = PackageManager.GET_PERMISSIONS or signingFlag()
        val accessibilitySet = accessibility.toSet()
        val notificationSet = notificationListeners.toSet()
        val adminSet = deviceAdmins.toSet()

        return runCatching {
            packageManager.getInstalledPackages(flags).mapNotNull { info ->
                runCatching { info.toInventoryItem(accessibilitySet, notificationSet, adminSet) }
                    .getOrNull()
            }.sortedBy { it.label.lowercase(Locale.getDefault()) }
        }.getOrDefault(emptyList())
    }

    private fun PackageInfo.toInventoryItem(
        accessibility: Set<String>,
        notificationListeners: Set<String>,
        deviceAdmins: Set<String>,
    ): AppInventoryItem {
        val appInfo = applicationInfo ?: error("No application info")
        val requested = requestedPermissions?.toList().orEmpty()
        return AppInventoryItem(
            packageName = packageName,
            label = runCatching { packageManager.getApplicationLabel(appInfo).toString() }
                .getOrDefault(packageName),
            versionName = versionName,
            isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
            isEnabled = appInfo.enabled,
            targetSdk = appInfo.targetSdkVersion,
            installer = installerPackage(packageName),
            signingSha256 = signingSha256(),
            sensitivePermissions = requested.filter { it in SENSITIVE_PERMISSIONS }.sorted(),
            hasAccessibility = packageName in accessibility,
            hasNotificationListener = packageName in notificationListeners,
            requestsOverlay = requested.contains("android.permission.SYSTEM_ALERT_WINDOW"),
            isDeviceAdmin = packageName in deviceAdmins,
            isDebuggable = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            allowsBackup = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP) != 0,
            usesCleartextTraffic =
                (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0,
            grantedSensitivePermissions = requested.count { permission ->
                permission in SENSITIVE_PERMISSIONS &&
                    runCatching {
                        packageManager.checkPermission(permission, packageName) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                    }.getOrDefault(false)
            },
        )
    }

    private fun signingFlag(): Int {
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
    }

    private fun PackageInfo.signingSha256(): String? {
        val signature = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.apkContentsSigners?.firstOrNull()
        } else {
            @Suppress("DEPRECATION")
            signatures?.firstOrNull()
        }
        return signature?.let { sig ->
            runCatching {
                MessageDigest.getInstance("SHA-256")
                    .digest(sig.toByteArray())
                    .joinToString(":") { byte -> "%02x".format(byte) }
            }.getOrNull()
        }
    }

    private fun installerPackage(packageName: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val source = packageManager.getInstallSourceInfo(packageName)
            source.installingPackageName ?: source.initiatingPackageName
        } else {
            @Suppress("DEPRECATION")
            packageManager.getInstallerPackageName(packageName)
        }
    }.getOrNull()

    private fun networkSnapshot(): NetworkSnapshot {
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: return NetworkSnapshot(
                connected = false,
                validated = null,
                transports = emptyList(),
                metered = null,
                vpnActive = false,
                dnsServers = emptyList(),
                privateDnsActive = null,
                privateDnsHost = null,
                proxy = null,
                interfaceName = null,
            )

        return runCatching {
            val network = manager.activeNetwork
            val capabilities = network?.let { manager.getNetworkCapabilities(it) }
            val link = network?.let { manager.getLinkProperties(it) }
            val transports = buildList {
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) add("Wi-Fi")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("Cellular")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("Ethernet")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) add("VPN")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true) add("Bluetooth")
            }
            NetworkSnapshot(
                connected = capabilities != null,
                validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                transports = transports,
                metered = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    ?.let { !it },
                vpnActive = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
                dnsServers = link?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty(),
                privateDnsActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    link?.isPrivateDnsActive
                } else {
                    null
                },
                privateDnsHost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    link?.privateDnsServerName
                } else {
                    null
                },
                proxy = link?.httpProxy?.let { proxyInfo ->
                    val host = proxyInfo.host
                    when {
                        !host.isNullOrBlank() -> "$host:${proxyInfo.port}"
                        proxyInfo.pacFileUrl != null -> "PAC ${proxyInfo.pacFileUrl}"
                        else -> "Configured"
                    }
                },
                interfaceName = link?.interfaceName,
            )
        }.getOrDefault(
            NetworkSnapshot(
                connected = false,
                validated = null,
                transports = emptyList(),
                metered = null,
                vpnActive = false,
                dnsServers = emptyList(),
                privateDnsActive = null,
                privateDnsHost = null,
                proxy = null,
                interfaceName = null,
            ),
        )
    }

    private fun securitySnapshot(
        network: NetworkSnapshot,
        apps: List<AppInventoryItem>,
    ): SecuritySnapshot {
        val adb = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED)
        }.getOrNull() == 1

        val developerOptions = runCatching {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            )
        }.getOrNull() == 1

        val patch = Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() }
        val patchAgeDays = patch?.let { value ->
            runCatching {
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value)
                    ?: return@runCatching null
                val age = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - date.time)
                age.coerceAtLeast(0)
            }.getOrNull()
        }

        return SecuritySnapshot(
            adbEnabled = adb,
            developerOptionsEnabled = developerOptions,
            accessibilityServices = accessibilityPackages(),
            notificationListeners = notificationListenerPackages(),
            deviceAdminPackages = apps.filter { it.isDeviceAdmin }.map { it.packageName },
            overlayRequesterPackages = apps.filter { it.requestsOverlay }.map { it.packageName },
            vpnActive = network.vpnActive,
            securityPatch = patch,
            patchAgeDays = patchAgeDays,
            userCertificatesNote = "Android does not expose the user certificate list to ordinary apps. Check Settings → Security → Encryption & credentials.",
            playProtectNote = "Play Protect status is not exposed through a public API. Check the Play Store app.",
        )
    }

    /** Lists SensorManager-reported sensor descriptors only; this does not activate or sample sensors. */
    private fun sensorInventory(): List<SensorInfo> {
        val manager = context.getSystemService(SensorManager::class.java)
            ?: return emptyList()
        return manager.getSensorList(Sensor.TYPE_ALL)
            .map { sensor ->
                SensorInfo(
                    name = sensor.name ?: "Unnamed sensor",
                    vendor = sensor.vendor ?: "Unknown",
                    type = sensor.type,
                    stringType = sensor.stringType ?: "android.sensor.unknown",
                    version = sensor.version,
                    resolution = sensor.resolution,
                    maximumRange = sensor.maximumRange,
                    powerMilliAmps = sensor.power,
                    minDelayMicros = sensor.minDelay,
                    isWakeUp = sensor.isWakeUpSensor,
                )
            }
            .sortedBy { it.stringType }
    }

    private fun deviceMonitorSnapshot(
        storage: com.privatefix.app.data.models.StorageInfo?,
        thermal: com.privatefix.app.data.models.ThermalInfo?,
    ): DeviceMonitorSnapshot? {
        val activityManager = context.getSystemService(ActivityManager::class.java)
            ?: return null
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val appMemory = Debug.MemoryInfo()
        runCatching { Debug.getMemoryInfo(appMemory) }

        return DeviceMonitorSnapshot(
            totalRamBytes = memoryInfo.totalMem,
            availableRamBytes = memoryInfo.availMem,
            lowMemory = memoryInfo.lowMemory,
            lowRamDevice = activityManager.isLowRamDevice,
            thresholdBytes = memoryInfo.threshold,
            processors = Runtime.getRuntime().availableProcessors(),
            abis = Build.SUPPORTED_ABIS.toList(),
            hardware = Build.HARDWARE ?: "Unknown",
            board = Build.BOARD ?: "Unknown",
            storage = storage,
            thermal = thermal,
            collectedAtMillis = System.currentTimeMillis(),
            appPssBytes = appMemory.totalPss.takeIf { it > 0 }?.times(1024L),
            appJavaHeapBytes = appMemory.getMemoryStat("summary.java-heap")
                ?.toLongOrNull()?.takeIf { it > 0 }?.times(1024L),
            appNativeHeapBytes = appMemory.getMemoryStat("summary.native-heap")
                ?.toLongOrNull()?.takeIf { it > 0 }?.times(1024L),
        )
    }

    private fun mediaSnapshot(): MediaSnapshot {
        val candidates = listOf(
            "com.android.providers.media.module",
            "com.android.providers.media",
        )
        val provider = candidates.firstNotNullOfOrNull { name ->
            runCatching { packageManager.getPackageInfo(name, 0) }.getOrNull()
        }

        return MediaSnapshot(
            providerPackage = provider?.packageName,
            providerVersion = provider?.versionName,
            providerEnabled = provider?.applicationInfo?.enabled,
            externalStorageState = Environment.getExternalStorageState(),
            mediaStoreAccessNote =
                "MediaProvider's private database cannot be read by an ordinary app. MediaStore counts also depend on granted media permissions, so they are not claimed here.",
            adbCommands = listOf(
                "adb logcat -s MediaProvider",
                "adb shell content query --uri content://media/external/file --projection _id:_display_name",
                "adb shell dumpsys media.extractor",
            ),
        )
    }

    /**
     * Bounded I/O latency sample inside the app cache: at most
     * [BENCHMARK_SAMPLE_BYTES] × [BENCHMARK_ITERATIONS] bytes and a hard 20 s cap.
     * It never reads or writes user files and never touches the database.
     */
    suspend fun runStorageIoBenchmark(): StorageIoBenchmark = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "storage_io_benchmark")
        val file = File(directory, "sample.bin")
        val payload = ByteArray(BENCHMARK_SAMPLE_BYTES) { index -> (index % 251).toByte() }
        val writeMillis = mutableListOf<Double>()
        val readMillis = mutableListOf<Double>()
        var failure: String? = null

        val finishedInTime = withTimeoutOrNull(BENCHMARK_TIMEOUT_MILLIS) {
            runCatching {
                directory.mkdirs()
                repeat(BENCHMARK_ITERATIONS) {
                    val writeStart = System.nanoTime()
                    FileOutputStream(file).use { stream ->
                        stream.write(payload)
                        stream.flush()
                        stream.fd.sync()
                    }
                    val writeElapsed = (System.nanoTime() - writeStart) / 1_000_000.0

                    val readStart = System.nanoTime()
                    val readBack = FileInputStream(file).use { stream -> stream.readBytes() }
                    val readElapsed = (System.nanoTime() - readStart) / 1_000_000.0

                    if (!readBack.contentEquals(payload)) {
                        error("Read-back verification failed.")
                    }
                    writeMillis += writeElapsed
                    readMillis += readElapsed
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failure = error.message ?: "Storage benchmark failed."
            }
            true
        }

        runCatching { file.delete() }
        runCatching { directory.delete() }

        val error = when {
            finishedInTime != true ->
                "Benchmark exceeded the 20 s limit; no latency value is reported."
            failure != null -> failure!!
            writeMillis.isEmpty() || readMillis.isEmpty() -> "No benchmark samples were recorded."
            else -> null
        }
        val completedAtMillis = System.currentTimeMillis()
        if (error != null) {
            return@withContext StorageIoBenchmark(
                medianWriteMillis = null,
                medianReadMillis = null,
                writeMegabytesPerSecond = null,
                readMegabytesPerSecond = null,
                sampleBytes = BENCHMARK_SAMPLE_BYTES,
                iterations = BENCHMARK_ITERATIONS,
                completedAtMillis = completedAtMillis,
                error = error,
            )
        }

        val medianWrite = writeMillis.sorted()[writeMillis.size / 2]
        val medianRead = readMillis.sorted()[readMillis.size / 2]
        StorageIoBenchmark(
            medianWriteMillis = medianWrite,
            medianReadMillis = medianRead,
            writeMegabytesPerSecond = throughputMegabytesPerSecond(BENCHMARK_SAMPLE_BYTES, medianWrite),
            readMegabytesPerSecond = throughputMegabytesPerSecond(BENCHMARK_SAMPLE_BYTES, medianRead),
            sampleBytes = BENCHMARK_SAMPLE_BYTES,
            iterations = BENCHMARK_ITERATIONS,
            completedAtMillis = completedAtMillis,
            error = null,
        )
    }

    private fun throughputMegabytesPerSecond(bytes: Int, millis: Double): Double =
        (bytes / 1_000_000.0) / (millis / 1_000.0).coerceAtLeast(0.001)

    private companion object {
        const val BENCHMARK_SAMPLE_BYTES = 128 * 1024
        const val BENCHMARK_ITERATIONS = 3
        const val BENCHMARK_TIMEOUT_MILLIS = 20_000L

        val SENSITIVE_PERMISSIONS = setOf(
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.READ_SMS",
            "android.permission.SEND_SMS",
            "android.permission.READ_CALL_LOG",
            "android.permission.WRITE_CALL_LOG",
            "android.permission.CALL_PHONE",
            "android.permission.READ_PHONE_STATE",
            "android.permission.BODY_SENSORS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.PACKAGE_USAGE_STATS",
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
        )
    }
}
