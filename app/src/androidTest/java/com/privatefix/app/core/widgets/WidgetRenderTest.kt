package com.privatefix.app.core.widgets

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.LayoutInflater
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import kotlin.math.abs

/**
 * Device tests for items 43/44 (battery and storage widgets), 46 (battery metric
 * values and the refresh path) and 110/111 (provider render/update/empty state).
 *
 * Each case binds a real [AppWidgetHost] widget id in the QA package so the provider's
 * `onUpdate`/`refresh` output is read back from the system, not from a hand-built
 * RemoteViews. `appwidget grantbind` is granted to the QA package before binding.
 *
 * The storage provider has no programmatic refresh API (roadmap item 44 feature gap);
 * only its `onUpdate` render path is exercised. Launcher placement/visual QA remains a
 * manual check.
 */
@RunWith(AndroidJUnit4::class)
class WidgetRenderTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val manager: AppWidgetManager by lazy { AppWidgetManager.getInstance(context) }
    private val batteryManager by lazy { context.getSystemService(BatteryManager::class.java) }

    private lateinit var host: AppWidgetHost
    private val bound = ArrayList<BoundWidget>()

    @Before
    fun setUp() {
        shell("appwidget grantbind --package ${context.packageName} --user 0")
        host = onMain { AppWidgetHost(context, HOST_ID).also { it.startListening() } }
    }

    @After
    fun tearDown() {
        if (::host.isInitialized) {
            onMain {
                bound.forEach { widget -> host.deleteAppWidgetId(widget.id) }
                host.stopListening()
            }
        }
        bound.clear()
    }

    /**
     * Items 43/110 (empty state): the battery widget layout starts with explicit
     * unavailable placeholders, so a host that has not received a data update never
     * shows stale values.
     */
    @Test
    fun batteryWidgetLayoutStartsWithExplicitUnavailablePlaceholders() {
        val view = LayoutInflater.from(context).inflate(R.layout.widget_battery, null)
        assertEquals("--%", text(view, R.id.widget_battery_level))
        assertEquals("Reading unavailable", text(view, R.id.widget_battery_status))
        assertEquals("Open Battery Lab", text(view, R.id.widget_battery_detail))
    }

    /**
     * Items 43/110: a bound battery widget receives the live capacity, the status that
     * matches ACTION_BATTERY_CHANGED and a detail line that routes to Battery Lab.
     */
    @Test
    fun batteryWidgetRendersLiveLevelStatusAndDetail() {
        val widget = bind(BatteryWidgetProvider::class.java)
        BatteryWidgetProvider().onUpdate(context, manager, intArrayOf(widget.id))

        val level = batteryLevel()
        if (level == null) {
            assertEquals(
                "--%",
                awaitText(widget, R.id.widget_battery_level) { it == "--%" },
            )
        } else {
            val rendered = awaitText(widget, R.id.widget_battery_level) {
                it.endsWith("%") && it.removeSuffix("%").toIntOrNull()?.let { value ->
                    abs(value - level) <= 1
                } == true
            }
            val reported = rendered.removeSuffix("%").toIntOrNull()
            assertNotNull("widget level was not numeric: $rendered", reported)
            assertTrue(
                "widget level $rendered does not match BatteryManager capacity $level",
                abs(reported!! - level) <= 1,
            )
        }

        assertEquals(
            expectedStatusText(),
            awaitText(widget, R.id.widget_battery_status) { it.isNotBlank() },
        )
        val detail = awaitText(widget, R.id.widget_battery_detail) { it.isNotBlank() }
        assertTrue(
            "battery widget detail lost its Battery Lab route: $detail",
            detail.contains("Battery Lab", ignoreCase = true),
        )
    }

    /**
     * Item 46: `BatteryWidgetProvider.refresh` updates every bound battery widget even
     * when no broadcast/scheduled update ran, and both widgets show the same reading.
     *
     * The production code has no caller for `refresh` (roadmap feature gap); this test
     * proves the API works when called.
     */
    @Test
    fun batteryWidgetRefreshUpdatesEveryBoundWidget() {
        val first = bind(BatteryWidgetProvider::class.java)
        val second = bind(BatteryWidgetProvider::class.java)
        BatteryWidgetProvider().onUpdate(context, manager, intArrayOf(first.id, second.id))
        awaitText(first, R.id.widget_battery_level) { NUMERIC_LEVEL.matches(it) }
        awaitText(second, R.id.widget_battery_level) { NUMERIC_LEVEL.matches(it) }

        onMain {
            first.view.findViewById<TextView>(R.id.widget_battery_level)?.text = "stale"
            second.view.findViewById<TextView>(R.id.widget_battery_level)?.text = "stale"
        }

        BatteryWidgetProvider.refresh(context)

        val firstLevel = awaitText(first, R.id.widget_battery_level) { NUMERIC_LEVEL.matches(it) }
        val secondLevel = awaitText(second, R.id.widget_battery_level) { NUMERIC_LEVEL.matches(it) }
        assertTrue("first widget was not refreshed: $firstLevel", firstLevel.endsWith("%"))
        assertEquals("bound battery widgets disagree after refresh", firstLevel, secondLevel)
    }

    /**
     * Items 44/111 (empty state): the storage widget layout starts with placeholders
     * rather than a zero/negative free-space value.
     */
    @Test
    fun storageWidgetLayoutStartsWithExplicitUnavailablePlaceholders() {
        val view = LayoutInflater.from(context).inflate(R.layout.widget_storage, null)
        assertEquals("--", text(view, R.id.widget_storage_free))
        assertEquals("Open Storage Care", text(view, R.id.widget_storage_detail))
    }

    /**
     * Items 44/111: a bound storage widget receives the current free bytes and a total
     * detail line that routes to Storage Care.
     */
    @Test
    fun storageWidgetRendersFreeSpaceAndTotalDetail() {
        val widget = bind(StorageWidgetProvider::class.java)
        StorageWidgetProvider().onUpdate(context, manager, intArrayOf(widget.id))

        val free = awaitText(widget, R.id.widget_storage_free) { it != "--" }
        assertTrue(
            "storage free space was not formatted as bytes: $free",
            STORAGE_VALUE.matches(free),
        )
        val detail = awaitText(widget, R.id.widget_storage_detail) { it.isNotBlank() }
        assertTrue(
            "storage detail lost its total/tap hint: $detail",
            detail.contains("total") && detail.contains("Storage Care"),
        )
        assertFalse(
            "storage widget fell back to the unavailable detail",
            detail.contains("Storage unavailable"),
        )
    }

    /**
     * Items 43/44/110/111: both receivers are exported and advertise the appwidget
     * provider metadata with the documented 30-minute update period and initial layout.
     */
    @Test
    fun widgetProvidersAreDeclaredWithExpectedMetadata() {
        val providers = manager.getInstalledProvidersForPackage(context.packageName, null)
        val battery = providers.firstOrNull {
            it.provider.className == BatteryWidgetProvider::class.java.name
        }
        val storage = providers.firstOrNull {
            it.provider.className == StorageWidgetProvider::class.java.name
        }
        assertNotNull("battery widget provider is not installed", battery)
        assertNotNull("storage widget provider is not installed", storage)

        assertEquals(R.layout.widget_battery, battery!!.initialLayout)
        assertEquals(1_800_000, battery.updatePeriodMillis)
        assertTrue("battery widget minWidth must be positive", battery.minWidth > 0)
        assertTrue("battery widget minHeight must be positive", battery.minHeight > 0)

        assertEquals(R.layout.widget_storage, storage!!.initialLayout)
        assertEquals(1_800_000, storage.updatePeriodMillis)
        assertTrue("storage widget minWidth must be positive", storage.minWidth > 0)
        assertTrue("storage widget minHeight must be positive", storage.minHeight > 0)

        listOf(BatteryWidgetProvider::class.java, StorageWidgetProvider::class.java).forEach {
            val receiver = context.packageManager.getReceiverInfo(
                ComponentName(context, it),
                PackageManager.GET_META_DATA,
            )
            assertTrue("${it.simpleName} receiver must be exported", receiver.exported)
            assertNotNull(
                "${it.simpleName} has no appwidget provider metadata",
                receiver.metaData,
            )
        }
    }

    // --- widget host plumbing -------------------------------------------------

    private fun bind(provider: Class<*>): BoundWidget {
        val id = onMain { host.allocateAppWidgetId() }
        val component = ComponentName(context, provider)
        var allowed = manager.bindAppWidgetIdIfAllowed(id, component)
        if (!allowed) {
            shell("appwidget grantbind --package ${context.packageName} --user 0")
            allowed = manager.bindAppWidgetIdIfAllowed(id, component)
        }
        assertTrue(
            "AppWidgetManager refused to bind ${provider.simpleName} (id=$id); " +
                "grantbind output: ${shell("appwidget grantbind --package ${context.packageName} --user 0")}",
            allowed,
        )
        val info = manager.getAppWidgetInfo(id)
        assertNotNull("no AppWidgetProviderInfo for bound id $id", info)
        val view = onMain { host.createView(context, id, info) }
        assertNotNull("AppWidgetHost.createView returned null for id $id", view)
        return BoundWidget(id, view!!).also { bound += it }
    }

    private fun batteryLevel(): Int? =
        batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }

    private fun expectedStatusText(): String {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(null, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(null, filter)
        }
        return when (sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1) {
            BatteryManager.BATTERY_STATUS_CHARGING,
            BatteryManager.BATTERY_STATUS_FULL,
            -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Status unavailable"
        }
    }

    private fun text(view: android.view.View, id: Int): String =
        view.findViewById<TextView>(id)?.text?.toString().orEmpty()

    private fun awaitText(
        widget: BoundWidget,
        id: Int,
        timeoutMillis: Long = 5_000,
        condition: (String) -> Boolean,
    ): String {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val value = onMain { widget.view.findViewById<TextView>(id)?.text?.toString().orEmpty() }
            if (condition(value)) return value
            SystemClock.sleep(50)
        }
        val last = onMain { widget.view.findViewById<TextView>(id)?.text?.toString().orEmpty() }
        assertTrue("widget view #$id never satisfied the condition; last value '$last'", condition(last))
        return last
    }

    private fun <T> onMain(block: () -> T): T {
        var value: T? = null
        instrumentation.runOnMainSync { value = block() }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    private fun shell(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return try {
            FileInputStream(descriptor.fileDescriptor).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        } finally {
            descriptor.close()
        }
    }

    private data class BoundWidget(val id: Int, val view: AppWidgetHostView)

    private companion object {
        const val HOST_ID = 0x51E7
        val STORAGE_VALUE = Regex("""\d+(?:\.\d+)? (?:GB|MB)""")
        val NUMERIC_LEVEL = Regex("""\d+%""")
    }
}
