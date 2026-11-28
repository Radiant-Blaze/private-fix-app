package com.privatefix.app.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.features.storage.StorageCareScreen
import com.privatefix.app.features.storage.StorageCareViewModel
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Item 84 screenshot smoke: render the real Storage Care surface in light, dark and
 * 2.0x font scale and persist PNGs for manual review.
 *
 * There is no golden-image framework in this project (no Roborazzi/Paparazzi/
 * screenshot-test dependency), so these tests do NOT claim pixel-perfect visual
 * verification. They only prove the surfaces render, differ by theme, and grow with
 * the font scale.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotSmokeTest {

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
    fun capturesLightDarkAndLargeFontSurfaces() {
        val viewModel = StorageCareViewModel(
            ApplicationProvider.getApplicationContext<Application>(),
        )
        viewModels += viewModel
        var themeMode by mutableStateOf(ThemeMode.LIGHT)
        var fontScale by mutableStateOf(1f)

        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
            ) {
                PhoneMonitorTheme(themeMode = themeMode) {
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
        rule.onNodeWithText("Storage Care").assertExists()

        val normalTitleHeight = rule.onNodeWithText("Storage Care")
            .fetchSemanticsNode().boundsInRoot.height
        val light = rule.onRoot().captureToImage()
        save(light, "qa-batch3-light.png")
        val lightLuminance = meanLuminance(light)

        rule.runOnUiThread { themeMode = ThemeMode.DARK }
        rule.waitForIdle()
        val dark = rule.onRoot().captureToImage()
        save(dark, "qa-batch3-dark.png")
        val darkLuminance = meanLuminance(dark)
        assertTrue(
            "Dark surface should be materially darker than light (light=$lightLuminance, dark=$darkLuminance)",
            lightLuminance > darkLuminance + 0.2,
        )

        rule.runOnUiThread {
            themeMode = ThemeMode.LIGHT
            fontScale = 2f
        }
        rule.waitForIdle()
        val largeTitleHeight = rule.onNodeWithText("Storage Care")
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "2.0x font scale should enlarge the title (normal=$normalTitleHeight, large=$largeTitleHeight)",
            largeTitleHeight > normalTitleHeight * 1.2f,
        )
        save(rule.onRoot().captureToImage(), "qa-batch3-large-font.png")
    }

    private fun meanLuminance(image: ImageBitmap): Double {
        val bitmap = image.asAndroidBitmap()
        val stepX = max(1, bitmap.width / 48)
        val stepY = max(1, bitmap.height / 96)
        var total = 0.0
        var samples = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                total += 0.2126 * android.graphics.Color.red(pixel) +
                    0.7152 * android.graphics.Color.green(pixel) +
                    0.0722 * android.graphics.Color.blue(pixel)
                samples += 1
                x += stepX
            }
            y += stepY
        }
        return if (samples == 0) 0.0 else total / samples / 255.0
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

