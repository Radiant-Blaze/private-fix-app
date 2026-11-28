package com.privatefix.app.features.apps

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.AppInventoryItem
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Item 77: Applications search, status filter and sort interact with one another. */
@RunWith(AndroidJUnit4::class)
class ApplicationsFilterSortTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun searchAndStatusFilterNarrowTheInventory() {
        showApplications()

        rule.onNodeWithTag("application-row-com.example.alpha").assertExists()
        rule.onNodeWithTag("application-row-com.example.bravo").assertExists()
        rule.onNodeWithTag("application-row-com.example.charlie").assertExists()

        // Permission-name matching: only Bravo requests audio capture.
        rule.onNode(hasSetTextAction()).performTextInput("audio")
        rule.onNodeWithTag("application-row-com.example.bravo").assertExists()
        rule.onNodeWithTag("application-row-com.example.alpha").assertDoesNotExist()
        rule.onNodeWithTag("application-row-com.example.charlie").assertDoesNotExist()

        rule.onNode(hasSetTextAction()).performTextClearance()

        // Status filter: Alpha is a system app.
        rule.onNodeWithText("User · 2").performClick()
        rule.onNodeWithTag("application-row-com.example.alpha").assertDoesNotExist()
        rule.onNodeWithTag("application-row-com.example.bravo").assertExists()
        rule.onNodeWithTag("application-row-com.example.charlie").assertExists()

        // Filter and search stack instead of replacing each other.
        rule.onNode(hasSetTextAction()).performTextInput("charlie")
        rule.onNodeWithTag("application-row-com.example.charlie").assertExists()
        rule.onNodeWithTag("application-row-com.example.bravo").assertDoesNotExist()
        rule.onNodeWithText("No matching applications").assertDoesNotExist()
    }

    @Test
    fun sortSelectionUpdatesOrderSummaryAndKeepsFilter() {
        showApplications()

        rule.onNodeWithText("Name A–Z").assertIsSelected()
        rule.onNodeWithTag("application-sort-summary").assertTextEquals("Sorted by Name A–Z")

        rule.onNodeWithText("Target SDK").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Target SDK").assertIsSelected()
        rule.onNodeWithTag("application-sort-summary").assertTextEquals("Sorted by Target SDK")
        assertTrue(
            "Target SDK sort must place Alpha (28), Charlie (30) and Bravo (34) in order",
            rowTop("com.example.alpha") < rowTop("com.example.charlie") &&
                rowTop("com.example.charlie") < rowTop("com.example.bravo"),
        )

        rule.onNodeWithText("Sensitive perms").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Sensitive perms").assertIsSelected()
        rule.onNodeWithTag("application-sort-summary").assertTextEquals("Sorted by Sensitive perms")
        assertTrue(
            "Sensitive-permission sort must place Bravo (2), Charlie (1) and Alpha (0) in order",
            rowTop("com.example.bravo") < rowTop("com.example.charlie") &&
                rowTop("com.example.charlie") < rowTop("com.example.alpha"),
        )

        // Applying a filter keeps the chosen sort visible and re-sorts the narrowed set.
        rule.onNodeWithText("User · 2").performClick()
        rule.onNodeWithTag("application-sort-summary").assertTextEquals("Sorted by Sensitive perms")
        rule.onNodeWithTag("application-row-com.example.alpha").assertDoesNotExist()
        rule.onNodeWithTag("application-row-com.example.bravo").assertExists()
        rule.onNodeWithTag("application-row-com.example.charlie").assertExists()
    }

    @Test
    fun noMatchExplainsFilteringAndClears() {
        showApplications()

        rule.onNode(hasSetTextAction()).performTextInput("zzzz-no-such-app")
        rule.onNodeWithText("No matching applications").assertIsDisplayed()
        rule.onNodeWithText("Change the search or widen the filter.").assertIsDisplayed()

        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNodeWithText("No matching applications").assertDoesNotExist()
        rule.onNodeWithTag("application-row-com.example.alpha").assertExists()
    }

    private fun rowTop(packageName: String): Float =
        rule.onNodeWithTag("application-row-$packageName")
            .fetchSemanticsNode()
            .boundsInRoot
            .top

    private fun showApplications() {
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                // The inventory header is tall; a smaller density keeps the
                // filtered rows composed in the test viewport without scrolling.
                CompositionLocalProvider(LocalDensity provides Density(0.5f)) {
                    ApplicationsScreen(apps = fixtureApps())
                }
            }
        }
        rule.waitForIdle()
    }

    private fun fixtureApps(): List<AppInventoryItem> = listOf(
        AppInventoryItem(
            packageName = "com.example.alpha",
            label = "Alpha",
            versionName = "1.0",
            isSystem = true,
            isEnabled = true,
            targetSdk = 28,
            installer = "com.android.vending",
            signingSha256 = null,
            sensitivePermissions = emptyList(),
            hasAccessibility = false,
            hasNotificationListener = false,
            requestsOverlay = false,
            isDeviceAdmin = false,
        ),
        AppInventoryItem(
            packageName = "com.example.bravo",
            label = "Bravo",
            versionName = "2.0",
            isSystem = false,
            isEnabled = true,
            targetSdk = 34,
            installer = null,
            signingSha256 = null,
            sensitivePermissions = listOf(
                "android.permission.CAMERA",
                "android.permission.RECORD_AUDIO",
            ),
            hasAccessibility = false,
            hasNotificationListener = false,
            requestsOverlay = false,
            isDeviceAdmin = false,
        ),
        AppInventoryItem(
            packageName = "com.example.charlie",
            label = "Charlie",
            versionName = "3.0",
            isSystem = false,
            isEnabled = true,
            targetSdk = 30,
            installer = "com.android.vending",
            signingSha256 = null,
            sensitivePermissions = listOf("android.permission.CAMERA"),
            hasAccessibility = false,
            hasNotificationListener = false,
            requestsOverlay = false,
            isDeviceAdmin = false,
        ),
    )
}
