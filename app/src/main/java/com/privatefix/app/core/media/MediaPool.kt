package com.privatefix.app.core.media

/**
 * A bounded, read-only reference to one image or video. The prober and perceptual
 * hasher never retain decoded bitmaps after processing an item.
 */
data class MediaPoolItem(
    val uriString: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
)
