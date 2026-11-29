package com.privatefix.app.domain.privacy

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON codec for the feature-owned watchlist baseline.
 *
 * The baseline stores only install metadata (identity, version, installer, signing
 * digest, permission names, special access flags). It never stores app contents, file
 * contents, usage statistics or coordinates.
 */
object AppBaselineCodec {

    /** Upper bound on apps kept in a single baseline. */
    const val MAX_APPS = 1500

    /** Upper bound on the serialized payload; larger stores are treated as unreadable. */
    const val MAX_JSON_CHARS = 1_500_000

    fun bound(capturedAtMillis: Long, apps: List<AppMetadata>): AppBaseline {
        val distinct = apps
            .filter { it.packageName.isNotBlank() }
            .distinctBy { it.packageName }
            .sortedBy { it.packageName }
        val bounded = if (distinct.size > MAX_APPS) distinct.take(MAX_APPS) else distinct
        return AppBaseline(
            capturedAtMillis = capturedAtMillis,
            apps = bounded,
            truncated = bounded.size != distinct.size,
        )
    }

    fun encode(baseline: AppBaseline): String {
        val bounded = bound(baseline.capturedAtMillis, baseline.apps)
        val root = JSONObject()
            .put("capturedAtMillis", bounded.capturedAtMillis)
            .put("truncated", bounded.truncated || baseline.truncated)
            .put("apps", JSONArray().apply {
                bounded.apps.forEach { app -> put(encodeApp(app)) }
            })
        return root.toString()
    }

    /**
     * Returns null for blank, oversized or malformed payloads so a corrupt preference
     * is never interpreted as "no apps installed".
     */
    fun decode(raw: String?): AppBaseline? {
        val value = raw?.takeIf { it.isNotBlank() } ?: return null
        if (value.length > MAX_JSON_CHARS) return null
        return runCatching {
            val root = JSONObject(value)
            val array = root.optJSONArray("apps") ?: JSONArray()
            val apps = buildList {
                val limit = minOf(array.length(), MAX_APPS)
                for (index in 0 until limit) {
                    val item = array.optJSONObject(index) ?: continue
                    decodeApp(item)?.let { app -> add(app) }
                }
            }
            val declaredTruncated = root.optBoolean("truncated", false)
            AppBaseline(
                capturedAtMillis = root.optLong("capturedAtMillis", 0L).coerceAtLeast(0L),
                apps = apps.distinctBy { it.packageName }.sortedBy { it.packageName },
                truncated = declaredTruncated || array.length() > MAX_APPS,
            )
        }.getOrNull()
    }

    private fun encodeApp(app: AppMetadata): JSONObject = JSONObject().apply {
        put("packageName", app.packageName)
        put("label", app.label)
        put("isSystem", app.isSystem)
        putNullable("versionName", app.versionName)
        putNullable("installer", app.installer)
        putNullable("signingSha256", app.signingSha256)
        put("permissions", JSONArray().apply {
            app.sensitivePermissions
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
                .forEach { put(it) }
        })
        val access = JSONObject()
        putNullableBoolean(access, "accessibility", app.specialAccess.accessibility)
        putNullableBoolean(access, "notificationListener", app.specialAccess.notificationListener)
        putNullableBoolean(access, "overlay", app.specialAccess.overlay)
        putNullableBoolean(access, "deviceAdmin", app.specialAccess.deviceAdmin)
        put("specialAccess", access)
    }

    private fun decodeApp(item: JSONObject): AppMetadata? {
        val packageName = item.optString("packageName").trim()
        if (packageName.isEmpty()) return null
        val permissions = item.optJSONArray("permissions")?.let { array ->
            buildList {
                for (index in 0 until minOf(array.length(), MAX_PERMISSIONS_PER_APP)) {
                    array.optString(index).trim().takeIf { it.isNotEmpty() }?.let { permission ->
                        add(permission)
                    }
                }
            }
        }.orEmpty()
        val access = item.optJSONObject("specialAccess")
        return AppMetadata(
            packageName = packageName,
            label = item.optString("label").ifBlank { packageName },
            versionName = item.optNullableString("versionName"),
            installer = item.optNullableString("installer"),
            signingSha256 = item.optNullableString("signingSha256"),
            sensitivePermissions = permissions.distinct().sorted(),
            specialAccess = AppSpecialAccess(
                accessibility = access?.optNullableBoolean("accessibility"),
                notificationListener = access?.optNullableBoolean("notificationListener"),
                overlay = access?.optNullableBoolean("overlay"),
                deviceAdmin = access?.optNullableBoolean("deviceAdmin"),
            ),
            isSystem = item.optBoolean("isSystem", false),
        )
    }

    private fun JSONObject.putNullable(key: String, value: String?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun putNullableBoolean(target: JSONObject, key: String, value: Boolean?) {
        if (value == null) target.put(key, JSONObject.NULL) else target.put(key, value)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() }
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        return optBoolean(key)
    }

    private const val MAX_PERMISSIONS_PER_APP = 256
}
