package com.privatefix.app.ui.navigation

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.models.ThemeMode
import com.privatefix.app.ui.theme.PhoneMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The primary bar is Home, Storage, Battery, More in that order. Each visible
 * label must invoke its own destination, so a mis-ordered enum or a shared
 * callback cannot point Storage at Settings.
 */
@RunWith(AndroidJUnit4::class)
class PrimaryNavigationBarTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun everyPrimaryItemNavigatesToItsOwnDestination() {
        val opened = mutableListOf<Destination>()
        rule.setContent {
            PhoneMonitorTheme(themeMode = ThemeMode.LIGHT) {
                PrivateFixBottomBar(
                    current = Destination.Overview,
                    onNavigate = { opened += it },
                )
            }
        }
        rule.waitForIdle()

        listOf("Home", "Storage", "Battery", "More").forEach { label ->
            rule.onNodeWithText(label).performClick()
            rule.waitForIdle()
        }

        assertEquals(
            listOf(
                Destination.Overview,
                Destination.StorageCare,
                Destination.BatteryLab,
                Destination.More,
            ),
            opened,
        )
    }
}
