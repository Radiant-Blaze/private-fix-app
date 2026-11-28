package com.privatefix.app.data.repositories

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.domain.StorageClassifier
import com.privatefix.app.domain.StorageExclusions
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Read-only SAF tree walk shared by the interactive scan and the notify-only
 * scheduled scan, so both paths always agree on depth, bounds, exclusions and
 * classification. It never writes, renames or deletes a file.
 */
class StorageScanner(private val context: Context) {

    data class Thresholds(
        val largeFileBytes: Long,
        val oldFileDays: Int,
        val zeroByteThresholdBytes: Long,
    )

    data class Result(
        val candidates: List<StorageCandidate>,
        val nomediaPresent: Boolean?,
        val truncated: Boolean,
        val error: String?,
    )

    suspend fun scanTree(
        treeUri: Uri,
        thresholds: Thresholds,
        exclusions: List<String> = emptyList(),
        onProgress: (path: String, folders: Int, files: Int) -> Unit = { _, _, _ -> },
    ): Result {
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (_: SecurityException) {
            return Result(
                candidates = emptyList(),
                nomediaPresent = null,
                truncated = false,
                error = "Folder access was revoked before the scan could start. " +
                    "The saved folder was kept — reselect it to restore access.",
            )
        } ?: return Result(
            candidates = emptyList(),
            nomediaPresent = null,
            truncated = false,
            error = "Selected folder is no longer accessible; it may have been moved or deleted, or its " +
                "access revoked. The saved folder was kept — reselect it to restore access.",
        )

        val files = mutableListOf<FoundFile>()
        val directories = ArrayDeque<Pair<DocumentFile, String>>()
        directories.add(root to (root.name ?: "Selected folder"))
        var truncated = false
        var revoked = false
        var visited = 0

        while (directories.isNotEmpty() && !revoked) {
            currentCoroutineContext().ensureActive()
            if (files.size >= MAX_FILES) {
                truncated = true
                break
            }
            val (directory, path) = directories.removeFirst()
            onProgress(path, visited, files.size)
            // A revoked SAF grant throws SecurityException mid-walk. Returning an
            // empty success here would look like "the folder became empty", so the
            // walk aborts with an explicit error and keeps the saved folder.
            val children = try {
                directory.listFiles()
            } catch (_: SecurityException) {
                revoked = true
                emptyArray()
            } catch (_: Exception) {
                emptyArray()
            }
            if (revoked) break
            for (child in children) {
                currentCoroutineContext().ensureActive()
                visited++
                if (visited > MAX_VISITED) {
                    truncated = true
                    break
                }
                if (visited % PROGRESS_ENTRY_INTERVAL == 0) {
                    onProgress(path, visited, files.size)
                }
                val childPath = "$path/${child.name ?: "unnamed"}"
                val childUri = child.uri.toString()
                if (child.isDirectory) {
                    // Protected folders are never walked, so their files can never
                    // reach results, counts, presets or totals.
                    if (StorageExclusions.isProtected(childUri, childPath, exclusions)) continue
                    if (childPath.count { it == '/' } <= MAX_DEPTH) {
                        directories.add(child to childPath)
                    } else {
                        truncated = true
                    }
                } else if (child.isFile) {
                    if (StorageExclusions.isProtected(childUri, childPath, exclusions)) continue
                    files += FoundFile(
                        uriString = childUri,
                        name = child.name ?: "unnamed",
                        relativePath = childPath,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        modifiedMillis = child.lastModified(),
                    )
                }
            }
        }

        currentCoroutineContext().ensureActive()
        return Result(
            candidates = StorageClassifier.classify(
                files.map { file ->
                    StorageClassifier.FileInfo(
                        uriString = file.uriString,
                        name = file.name,
                        relativePath = file.relativePath,
                        sizeBytes = file.sizeBytes,
                        modifiedMillis = file.modifiedMillis,
                    )
                },
                thresholds = StorageClassifier.Thresholds(
                    largeFileBytes = thresholds.largeFileBytes,
                    oldFileDays = thresholds.oldFileDays,
                    zeroByteThresholdBytes = thresholds.zeroByteThresholdBytes,
                ),
            ),
            nomediaPresent = runCatching { root.findFile(".nomedia") != null }.getOrNull(),
            truncated = truncated,
            error = if (revoked) {
                "Folder access was revoked while scanning. The saved folder was kept — " +
                    "reselect it to restore access."
            } else {
                null
            },
        )
    }

    private data class FoundFile(
        val uriString: String,
        val name: String,
        val relativePath: String,
        val sizeBytes: Long,
        val modifiedMillis: Long,
    )

    private companion object {
        const val MAX_DEPTH = 12
        const val MAX_FILES = 20_000
        const val MAX_VISITED = 40_000
        const val PROGRESS_ENTRY_INTERVAL = 250
    }
}
