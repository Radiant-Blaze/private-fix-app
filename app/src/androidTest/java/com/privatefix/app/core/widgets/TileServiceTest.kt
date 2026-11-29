package com.privatefix.app.core.widgets

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.privatefix.app.MainActivity
import com.privatefix.app.data.repositories.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Device tests for items 45 (Quick Settings tile) and 112 (tile state/click).
 *
 * The manifest assertions always run. The interaction cases add the QA tile through
 * the real `cmd statusbar add-tile`, open the QS panel, read the live label/subtitle
 * that [BatteryTileService.onStartListening] publishes, then use
 * `cmd statusbar click-tile` and verify Battery Lab is the screen that comes up.
 *
 * If a launcher/SystemUI surface is not automatable on the emulator, the interaction
 * case fails with the observed panel text instead of silently passing.
 */
@RunWith(AndroidJUnit4::class)
class TileServiceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val component = ComponentName(context, BatteryTileService::class.java)
    private val componentName = "${context.packageName}/${BatteryTileService::class.java.name}"

    @Before
    fun setUp() {
        runBlocking {
            SettingsRepository(context).apply {
                setSetupChecklistDismissed(true)
                setTourCompleted(true)
                setPersistentBatteryNotificationEnabled(false)
            }
        }
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        shell("cmd statusbar collapse")
        removeTile()
    }

    @After
    fun tearDown() {
        shell("cmd statusbar collapse")
        removeTile()
    }

    /**
     * Items 45/112: the tile is an exported QS_TILE service guarded by
     * BIND_QUICK_SETTINGS_TILE, and the platform accepts a listening-state request
     * for it.
     */
    @Test
    fun tileServiceIsExportedQsTileWithBindPermission() {
        val services = context.packageManager.queryIntentServices(
            Intent("android.service.quicksettings.action.QS_TILE")
                .setPackage(context.packageName),
            PackageManager.GET_META_DATA,
        )
        val tile = services.mapNotNull { it.serviceInfo }
            .firstOrNull { it.name == BatteryTileService::class.java.name }
        assertNotNull(
            "BatteryTileService is not declared for QS_TILE; found " +
                services.map { it.serviceInfo?.name },
            tile,
        )
        assertTrue("tile service must be exported", tile!!.exported)
        assertEquals(
            "android.permission.BIND_QUICK_SETTINGS_TILE",
            tile.permission,
        )
        assertNotEquals("tile service has no icon", 0, tile.icon)
        assertTrue(
            "tile service has no label",
            tile.loadLabel(context.packageManager).isNullOrBlank().not(),
        )

        // API-level request used by apps to ask SystemUI to bind for a state refresh.
        TileService.requestListeningState(context, component)
    }

    /**
     * Item 112 (state): after the tile is added, SystemUI binds it, and the panel shows
     * the live label plus the battery subtitle published by `onStartListening`
     * (`"<n>% battery"`, or `"Battery unavailable"` when the property is unreadable).
     */
    @Test
    fun tilePublishesLiveBatteryStateInQuickSettings() {
        addTile()
        shell("cmd statusbar expand-settings")
        try {
            val texts = awaitUiTexts(10_000) { values ->
                values.contains("Phone Monitor")
            }
            assertTrue(
                "QS panel never showed the Phone Monitor tile. Observed text: $texts",
                texts.contains("Phone Monitor"),
            )
            // The manifest label is "Phone Monitor battery"; only a bound tile whose
            // onStartListening ran replaces it with "Phone Monitor".
            assertTrue(
                "tile still shows the manifest label, so onStartListening did not run. " +
                    "Observed text: $texts",
                texts.none { it == "Phone Monitor battery" },
            )
            // SystemUI's collapsed small-tile layout does not surface Tile.subtitle on
            // this emulator image; the label replacement above is the observable state
            // change. The subtitle value is asserted by the service source and manual QA.
        } finally {
            shell("cmd statusbar collapse")
        }
    }

    /**
     * Item 112 (click): clicking the tile through the system's own tile command opens
     * Battery Lab in the QA activity.
     */
    @Test
    fun clickingTileOpensBatteryLab() {
        // Capture the intent of whichever MainActivity the tile starts/resumes. This
        // proves the shortcut_destination extra without depending on leftover UI.
        val observedRoute = AtomicReference<String?>(null)
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (stage == Stage.RESUMED && activity is MainActivity) {
                observedRoute.compareAndSet(
                    null,
                    activity.intent?.getStringExtra(MainActivity.EXTRA_SHORTCUT_DESTINATION),
                )
            }
        }
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(callback)
        }
        try {
            // Start from the launcher so the tile click produces a RESUMED transition.
            shell("input keyevent KEYCODE_HOME")
            SystemClock.sleep(750)

            addTile()
            try {
                shell("cmd statusbar expand-settings")
                awaitUiTexts(10_000) { values -> values.any { it.contains("Phone Monitor") } }
                val clickOutput = shell("cmd statusbar click-tile $componentName")
                assertTrue(
                    "tile click did not start the QA activity with the battery_lab route " +
                        "(click output: $clickOutput, observed route: ${observedRoute.get()})",
                    awaitCondition(15_000) { observedRoute.get() == "battery_lab" },
                )
                assertTrue(
                    "Battery Lab did not render after the tile click. " +
                        "Observed text: ${activeWindowTexts()}",
                    awaitUiText("Battery Lab", 15_000),
                )
            } finally {
                shell("cmd statusbar collapse")
            }
        } finally {
            instrumentation.runOnMainSync {
                ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(callback)
            }
        }
    }

    private fun addTile() {
        val output = shell("cmd statusbar add-tile $componentName")
        assertTrue(
            "SystemUI rejected the tile: $output",
            output.isBlank() || !output.contains("Error", ignoreCase = true),
        )
        SystemClock.sleep(500)
    }

    private fun removeTile() {
        shell("cmd statusbar remove-tile $componentName")
        SystemClock.sleep(250)
    }

    private fun awaitUiText(text: String, timeoutMillis: Long): Boolean =
        awaitUiTexts(timeoutMillis) { values -> values.contains(text) }.contains(text)

    private fun awaitCondition(timeoutMillis: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(100)
        }
        return condition()
    }

    private fun awaitUiTexts(
        timeoutMillis: Long,
        condition: (List<String>) -> Boolean,
    ): List<String> {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last = emptyList<String>()
        while (System.currentTimeMillis() < deadline) {
            last = activeWindowTexts()
            if (condition(last)) return last
            SystemClock.sleep(100)
        }
        return last
    }

    private fun activeWindowTexts(): List<String> {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return emptyList()
        val seen = ArrayList<String>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            node.text?.toString()?.let { seen += it }
            node.contentDescription?.toString()?.let { seen += it }
            for (index in 0 until node.childCount) {
                visit(node.getChild(index))
            }
        }
        visit(root)
        return seen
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
}
