package com.privatefix.app.core.media

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.privatefix.app.domain.StorageExclusions
import com.privatefix.app.domain.media.MediaKinds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Bounded read-only walk of the selected SAF tree used when the user explicitly
 * asks to inspect all media in that folder rather than only the current candidate
 * results. It never writes or deletes and reports truncation instead of implying a
 * complete inventory.
 */
class MediaTreeWalker(private val context: Context) {

    data class Result(
        val items: List<MediaPoolItem>,
        val truncated: Boolean,
        val error: String?,
    )

    suspend fun collect(
        treeUri: Uri,
        limit: Int = DEFAULT_LIMIT,
        exclusions: List<String> = emptyList(),
        mediaFilter: (String) -> Boolean = { MediaKinds.isMedia(it) },
        onProgress: (folders: Int, files: Int) -> Unit = { _, _ -> },
    ): Result {
        if (limit <= 0) {
            return Result(emptyList(), truncated = false, error = "Media inspection limit must be positive.")
        }
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (_: SecurityException) {
            return Result(
                emptyList(),
                truncated = false,
                error = "Folder access was revoked before media inspection could start.",
            )
        } ?: return Result(
            emptyList(),
            truncated = false,
            error = "Selected folder is no longer accessible; reselect it and try again.",
        )

        val items = mutableListOf<MediaPoolItem>()
        val directories = ArrayDeque<Pair<DocumentFile, String>>()
        directories.add(root to (root.name ?: "Selected folder"))
        var folders = 0
        var visitedFiles = 0
        var visitedEntries = 0
        var truncated = false

        walk@ while (directories.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            if (items.size >= limit) {
                truncated = true
                break
            }
            val (directory, path) = directories.removeFirst()
            folders++
            onProgress(folders, visitedFiles)
            val children = try {
                directory.listFiles()
            } catch (_: SecurityException) {
                return Result(
                    items.toList(),
                    truncated = true,
                    error = "Folder access was revoked during media inspection. Results are partial.",
                )
            } catch (_: Exception) {
                truncated = true
                emptyArray()
            }
            for (child in children) {
                currentCoroutineContext().ensureActive()
                visitedEntries++
                if (visitedEntries > MAX_VISITED_ENTRIES) {
                    truncated = true
                    break@walk
                }
                val name = child.name ?: continue
                val childPath = "$path/$name"
                val childUri = child.uri.toString()
                if (StorageExclusions.isProtected(childUri, childPath, exclusions)) continue
                if (child.isDirectory) {
                    if (childPath.count { it == '/' } <= MAX_DEPTH) {
                        directories.add(child to childPath)
                    } else {
                        truncated = true
                    }
                    continue
                }
                if (!child.isFile) continue
                visitedFiles++
                if (!mediaFilter(name)) continue
                items += MediaPoolItem(
                    uriString = childUri,
                    displayName = name,
                    relativePath = childPath,
                    sizeBytes = child.length().coerceAtLeast(0L),
                )
                if (items.size >= limit) {
                    truncated = true
                    break@walk
                }
            }
        }

        currentCoroutineContext().ensureActive()
        return Result(items.toList(), truncated = truncated, error = null)
    }

    private companion object {
        const val DEFAULT_LIMIT = 200
        const val MAX_DEPTH = 8
        const val MAX_VISITED_ENTRIES = 40_000
    }
}
