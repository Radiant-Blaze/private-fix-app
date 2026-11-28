package com.privatefix.app.data.repositories

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.privatefix.app.data.models.DeviceInfo
import java.util.Locale

class DeviceInfoRepository(private val context: Context) {

    fun readDeviceInfo(): DeviceInfo {
        val deviceName = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()

        val memory = runCatching {
            val manager = context.getSystemService(ActivityManager::class.java)
            val info = ActivityManager.MemoryInfo()
            manager?.getMemoryInfo(info)
            info
        }.getOrNull()

        return DeviceInfo(
            manufacturer = Build.MANUFACTURER
                ?.replaceFirstChar { it.titlecase(Locale.getDefault()) }
                ?.ifBlank { "Unknown" }
                ?: "Unknown",
            model = Build.MODEL?.ifBlank { "Unknown" } ?: "Unknown",
            deviceName = deviceName?.takeIf { it.isNotBlank() },
            androidVersion = Build.VERSION.RELEASE?.ifBlank { "Unknown" } ?: "Unknown",
            sdkInt = Build.VERSION.SDK_INT,
            totalRamBytes = memory?.totalMem,
            availableRamBytes = memory?.availMem,
            thresholdBytes = memory?.threshold,
            lowMemory = memory?.lowMemory,
            processorCount = Runtime.getRuntime().availableProcessors(),
        )
    }
}
