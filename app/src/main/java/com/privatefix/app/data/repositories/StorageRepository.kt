package com.privatefix.app.data.repositories

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import com.privatefix.app.data.models.ExternalVolume
import com.privatefix.app.data.models.StorageInfo
import com.privatefix.app.data.models.VolumeSpace
import java.io.File

/**
 * Reads only aggregate volume space with StatFs. It never walks the filesystem,
 * never asks for all-files access and never opens another app's private directory.
 */
class StorageRepository(private val context: Context) {


    fun readStorageInfo(): StorageInfo {
        val internal = readVolume(Environment.getDataDirectory())
        return StorageInfo(
            internal = internal,
            externalVolumes = readExternalVolumes(),
        )
    }

    private fun readExternalVolumes(): List<ExternalVolume> {
        val appDirs = runCatching {
            context.getExternalFilesDirs(null).filterNotNull()
        }.getOrDefault(emptyList())

        // The first entry is the emulated primary volume, which shares the data
        // partition already reported as internal storage. Only extra volumes are listed.
        if (appDirs.size <= 1) return emptyList()

        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val volumes = runCatching {
            storageManager?.storageVolumes.orEmpty()
        }.getOrDefault(emptyList())

        return appDirs.drop(1).mapNotNull { appDir ->
            val root = File(appDir.absolutePath.substringBefore("/Android/"))
            val space = readVolume(root) ?: return@mapNotNull null
            val volume = volumes.firstOrNull { it.uuid == root.name }
            val description = volume?.getDescription(context)?.takeIf { it.isNotBlank() }
            val label = description ?: if (volume?.isRemovable == true) {
                "Removable storage"
            } else {
                "External storage"
            }
            ExternalVolume(label = label, space = space)
        }
    }

    private fun readVolume(file: File): VolumeSpace? = runCatching {
        val stat = StatFs(file.absolutePath)
        val total = stat.totalBytes
        if (total <= 0L) {
            null
        } else {
            VolumeSpace(
                totalBytes = total,
                availableBytes = stat.availableBytes.coerceIn(0L, total),
            )
        }
    }.getOrNull()

}
