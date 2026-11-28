package com.privatefix.app.ui

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.storage.StorageCareScreen
import com.privatefix.app.features.storage.StorageCareViewModel
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Item 83: forcing RTL must render the real Storage Care screen without a crash and
 * without overlapping text bounds. Strings stay English on purpose; translated
 * resources are explicitly out of scope for this batch.
 */
@RunWith(AndroidJUnit4::class)
class RtlLayoutTest {

    @get:Rule
    val rule = createComposeRule()

    private val viewModels = mutableListOf<StorageCareViewModel>()

    @After
    fun releaseViewModels() {
        viewModels.forEach { viewModel ->
            runCatching {
                val clear = androidx.lifecycle.ViewModel::class.java
                    .getDeclaredMethod("clear\$lifecycle_viewmodel_release")
                clear.isAccessible = true
                clear.invoke(viewModel)
            }
        }
        viewModels.clear()
    }

    @Test
    fun compactRtlRendersMirroredWithoutOverlap() {
        showRtl(widthDp = 400)

        rule.onNodeWithText("Storage Care").assertIsDisplayed()
        rule.onNodeWithText("Inspection").assertIsDisplayed()

        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val title = rule.onNodeWithText("Storage Care").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Title should align to the right (start) edge in RTL: title center ${title.center.x}, root center ${root.width / 2f}",
            title.center.x > root.width / 2f,
        )

        assertNoOverlappingTextNodes()
        save(rule.onRoot().captureToImage(), "qa-batch3-rtl-compact.png")
    }

    @Test
    fun twoPaneRtlRendersWithoutOverlap() {
        showRtl(widthDp = 700)

        assertEquals(
            "RTL at Medium width still uses two panes",
            2,
            rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size,
        )
        rule.onNodeWithText("Storage Care").assertIsDisplayed()
        rule.onNodeWithText("Candidate set").assertIsDisplayed()

        assertNoOverlappingTextNodes()
        save(rule.onRoot().captureToImage(), "qa-batch3-rtl-two-pane.png")
    }

    private fun showRtl(widthDp: Int) {
        val viewModel = StorageCareViewModel(
            ApplicationProvider.getApplicationContext<Application>(),
        )
        viewModels += viewModel
        val windowWidthPx = InstrumentationRegistry.getInstrumentation()
            .targetContext
            .resources
            .displayMetrics
            .widthPixels
        rule.setContent {
            val baseDensity = LocalDensity.current
            val configuration = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = widthDp
            }
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(
                    density = windowWidthPx.toFloat() / widthDp,
                    fontScale = baseDensity.fontScale,
                ),
            ) {
                PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        StorageCareScreen(viewModel = viewModel)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    /**
     * Every merged text node must occupy its own box. A positive-area intersection
     * between two distinct text nodes would mean labels were laid on top of each
     * other by the mirrored layout.
     */
    private fun assertNoOverlappingTextNodes() {
        val rects = rule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
        )
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text)
                if (text.isNullOrEmpty()) null
                else node.boundsInRoot.takeIf { it.width > 0f && it.height > 0f }
            }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val a = rects[i]
                val b = rects[j]
                val overlapWidth = min(a.right, b.right) - max(a.left, b.left)
                val overlapHeight = min(a.bottom, b.bottom) - max(a.top, b.top)
                assertTrue(
                    "RTL text nodes overlap: $a vs $b",
                    overlapWidth <= 1f || overlapHeight <= 1f,
                )
            }
        }
    }

    private fun save(image: ImageBitmap, name: String) {
        val directory = InstrumentationRegistry.getInstrumentation()
            .targetContext
            .getExternalFilesDir("batch3-screenshots")
            ?: error("External files directory unavailable")
        directory.mkdirs()
        val file = File(directory, name)
        FileOutputStream(file).use { output ->
            assertTrue(
                "PNG encode failed for $name",
                image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, output),
            )
        }
        assertTrue("Screenshot $name is empty", file.length() > 0L)
    }
}

