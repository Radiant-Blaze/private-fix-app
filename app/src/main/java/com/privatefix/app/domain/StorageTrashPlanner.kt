package com.privatefix.app.domain

/**
 * Android's MediaStore trash request accepts MediaStore content URIs and absolute
 * shared-storage paths it can resolve. SAF tree/document URIs and arbitrary
 * providers cannot be assumed. Keeping the eligibility decision pure makes the UI
 * honest before launch: unsupported items are reported, never silently dropped.
 */
object StorageTrashPlanner {
    data class Plan(
        val eligible: List<String>,
        val unsupported: List<String>,
        val unsupportedReasons: Map<String, String> = emptyMap(),
    ) {
        /** True only when every requested item can use the system trash. */
        val canRequest: Boolean get() = eligible.isNotEmpty() && unsupported.isEmpty()

        /** Some items can never use the trash and need the permanent path instead. */
        val requiresPermanentDeletion: Boolean get() = unsupported.isNotEmpty()

        fun reasonFor(uri: String): String? = unsupportedReasons[uri]
    }

    /**
     * One MediaStore row's [android.provider.MediaStore.MediaColumns.IS_TRASHED]
     * reading. The distinction matters after a confirmed system dialog: the system
     * may apply only part of a batch, and a row that no longer exists can never be
     * restored even though it is not "trashed" either.
     */
    enum class TrashState {
        TRASHED,
        NOT_TRASHED,
        /** The MediaStore row is gone: emptied by Android, expired, or otherwise removed. */
        UNAVAILABLE,
        /** The query failed, so no conclusion may be shown as fact. */
        UNKNOWN,
    }

    /** Per-item classification after a trash confirmation, used for partial results. */
    data class TrashOutcome(
        val confirmed: List<String>,
        val pending: List<String>,
        val unavailable: List<String>,
    ) {
        val partial: Boolean get() = pending.isNotEmpty() || unavailable.isNotEmpty()
    }

    /** Per-item classification before requesting a restore. */
    data class RestoreOutcome(
        val restorable: List<String>,
        val alreadyRestored: List<String>,
        val unavailable: List<String>,
        val unknown: List<String>,
    ) {
        val canRequest: Boolean get() = restorable.isNotEmpty()
    }

    /** Highest supported API for [android.provider.MediaStore.createTrashRequest]. */
    const val SYSTEM_TRASH_MIN_SDK = 30

    /**
     * API gate for the media trash path. Below Android 11 the platform has no
     * user-confirmed trash request, so media falls back to the reviewed permanent
     * path. Kept pure so the gate is testable without a device.
     */
    fun supportsSystemTrash(sdkInt: Int): Boolean = sdkInt >= SYSTEM_TRASH_MIN_SDK

    fun plan(candidates: List<String>): Plan {
        val eligible = mutableListOf<String>()
        val unsupported = mutableListOf<String>()
        val reasons = mutableMapOf<String, String>()
        candidates.forEach { uri ->
            val normalized = uri.trim()
            when {
                normalized.startsWith("content://media/") -> eligible += normalized
                // Absolute paths are resolved through MediaStore by the Android layer.
                normalized.startsWith("/") -> eligible += normalized
                else -> {
                    unsupported += normalized
                    reasons[normalized] = rejectionReason(normalized)
                }
            }
        }
        return Plan(eligible, unsupported, reasons)
    }

    /**
     * Restore is narrower than trash: only MediaStore items that were moved to the
     * system trash can be requested back. Arbitrary providers are never assumed.
     */
    fun planRestore(candidates: List<String>): Plan {
        val eligible = mutableListOf<String>()
        val unsupported = mutableListOf<String>()
        val reasons = mutableMapOf<String, String>()
        candidates.forEach { uri ->
            val normalized = uri.trim()
            if (normalized.startsWith("content://media/")) {
                eligible += normalized
            } else {
                unsupported += normalized
                reasons[normalized] =
                    "Only MediaStore items can be restored from the system trash; this item uses another source."
            }
        }
        return Plan(eligible, unsupported, reasons)
    }

    /** Classifies a trash request's per-item results without inventing success. */
    fun assessTrash(states: Map<String, TrashState>): TrashOutcome {
        val confirmed = mutableListOf<String>()
        val pending = mutableListOf<String>()
        val unavailable = mutableListOf<String>()
        states.forEach { (uri, state) ->
            when (state) {
                TrashState.TRASHED -> confirmed += uri
                TrashState.UNAVAILABLE -> unavailable += uri
                TrashState.NOT_TRASHED, TrashState.UNKNOWN -> pending += uri
            }
        }
        return TrashOutcome(confirmed, pending, unavailable)
    }

    /** Classifies a restore request's per-item results; only TRASHED items are requestable. */
    fun assessRestore(states: Map<String, TrashState>): RestoreOutcome {
        val restorable = mutableListOf<String>()
        val alreadyRestored = mutableListOf<String>()
        val unavailable = mutableListOf<String>()
        val unknown = mutableListOf<String>()
        states.forEach { (uri, state) ->
            when (state) {
                TrashState.TRASHED -> restorable += uri
                TrashState.NOT_TRASHED -> alreadyRestored += uri
                TrashState.UNAVAILABLE -> unavailable += uri
                TrashState.UNKNOWN -> unknown += uri
            }
        }
        return RestoreOutcome(restorable, alreadyRestored, unavailable, unknown)
    }

    private fun rejectionReason(uri: String): String = when {
        uri.startsWith("content://com.android.externalstorage.documents/") ->
            "Storage Access Framework document URIs cannot be moved to the system trash by MediaStore; " +
                "permanent deletion is the only path for this item."
        uri.startsWith("content://") ->
            "This provider is not MediaStore, so the system trash cannot be requested; " +
                "permanent deletion is the only path for this item."
        else ->
            "Unrecognized URI; only MediaStore items and absolute shared-storage paths can use the system trash."
    }
}
