package com.privatefix.app.features.storage

import android.app.Application
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.models.CandidateReason
import com.privatefix.app.data.models.StorageCandidate
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.max
import kotlin.math.min

/**
 * Item 80: Storage Care keeps a single scrollable pane in the Compact width class
 * and splits status/candidates from the review pane in Medium and Expanded. The
 * selection and dry-run guards stay visible in both arrangements.
 */
@RunWith(AndroidJUnit4::class)
class StorageAdaptiveLayoutTest {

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
    fun compactWidthUsesSinglePane() {
        showStorage(widthDp = 400)

        assertEquals("Compact must expose exactly one scrollable pane", 1, scrollableCount())
        rule.onNodeWithText("Storage Care").assertIsDisplayed()
        rule.onNodeWithText("Inspection").assertIsDisplayed()
    }

    @Test
    fun mediumWidthUsesTwoPanes() {
        showStorage(widthDp = 700)

        assertEquals("Medium must expose two scrollable panes", 2, scrollableCount())
        assertPanesAreSideBySide()
    }

    @Test
    fun expandedWidthUsesTwoPanes() {
        showStorage(widthDp = 1000)

        assertEquals("Expanded must expose two scrollable panes", 2, scrollableCount())
        assertPanesAreSideBySide()
    }

    @Test
    fun compactLayoutKeepsSelectionAndDryRunSafeguards() {
        showStorage(widthDp = 400, state = candidateState())

        revealReviewButton()
        assertSafeguardCopy()
        rule.onNodeWithText("Review 1").performClick()
        assertDryRunGuard()
    }

    @Test
    fun twoPaneLayoutKeepsSelectionAndDryRunSafeguards() {
        showStorage(widthDp = 700, state = candidateState())

        rule.onNodeWithText("Review 1").performScrollTo()
        rule.onNodeWithText("Review 1").assertIsDisplayed()
        assertSafeguardCopy()
        rule.onNodeWithText("Review 1").performClick()
        assertDryRunGuard()
    }

    private fun showStorage(widthDp: Int, state: StorageCareUiState? = null) {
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
            // Scale dp so the claimed width class actually fits the 720px test window;
            // otherwise a 700dp two-pane row is squeezed into 360dp.
            val density = Density(
                density = windowWidthPx.toFloat() / widthDp,
                fontScale = baseDensity.fontScale,
            )
            CompositionLocalProvider(
                LocalConfiguration provides configuration,
                LocalDensity provides density,
            ) {
                PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                    StorageCareScreen(viewModel = viewModel)
                }
            }
        }
        rule.waitForIdle()
        if (state != null) {
            viewModel.seed(state)
        }
        rule.waitForIdle()
    }

    /** The view model has no public state setter; seed the flow it already exposes. */
    private fun StorageCareViewModel.seed(state: StorageCareUiState) {
        val field = StorageCareViewModel::class.java.getDeclaredField("_state")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(this) as MutableStateFlow<StorageCareUiState>
        flow.value = state
    }

    private fun scrollableCount(): Int =
        rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size

    private fun assertPanesAreSideBySide() {
        rule.onNodeWithText("Storage Care").assertIsDisplayed()
        rule.onNodeWithText("Candidate set").assertExists()

        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val header = rule.onNodeWithText("Storage Care").fetchSemanticsNode().boundsInRoot
        val review = rule.onNodeWithText("Review").fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Status pane should start on the left (header at ${header.left}, root ${root.width})",
            header.left < root.width * 0.4f,
        )
        assertTrue(
            "Review pane should start on the right (review at ${review.left}, root ${root.width})",
            review.left > root.width * 0.4f,
        )
        assertTrue(
            "Panes should share vertical space instead of stacking",
            max(header.top, review.top) < min(header.bottom, review.bottom),
        )
    }

    private fun revealReviewButton() {
        // One vertical list in Compact; candidate filter rows are not composed yet.
        rule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasText("Review 1"))
        rule.onNodeWithText("Review 1").assertIsDisplayed()
    }

    private fun assertSafeguardCopy() {
        rule.onNodeWithText(
            "1 of 1 selected · selection is not deletion",
            substring = true,
        ).assertExists()
        rule.onNodeWithText(
            "Only the confirmation deletes. Hashing is read-only.",
        ).assertExists()
        rule.onAllNodesWithText("Delete permanently").assertCountEquals(0)
    }

    private fun assertDryRunGuard() {
        rule.onNodeWithText("Review deletion manifest").assertIsDisplayed()
        rule.onNodeWithText("Deletion dry run").assertExists()
        rule.onNodeWithText(
            "Nothing is deleted by the dry run.",
            substring = true,
        ).assertExists()
        rule.onNodeWithText("Run dry run").assertExists()
        rule.onNodeWithText("Delete permanently").assertIsNotEnabled()
    }

    private fun candidateState(): StorageCareUiState {
        val uri = "content://media/external/images/media/100"
        return StorageCareUiState(
            candidates = listOf(
                StorageCandidate(
                    uriString = uri,
                    name = "qa-photo.jpg",
                    relativePath = "DCIM/qa-photo.jpg",
                    sizeBytes = 4096L,
                    modifiedMillis = 1_700_000_000_000L,
                    reasons = listOf(CandidateReason.LARGE_FILE),
                ),
            ),
            selectedUris = setOf(uri),
            lastScanMillis = 1_700_000_100_000L,
            largeFileMb = 1,
        )
    }
}

