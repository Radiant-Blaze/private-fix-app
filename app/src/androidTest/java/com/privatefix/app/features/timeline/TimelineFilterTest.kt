package com.privatefix.app.features.timeline

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.privatefix.app.data.local.ChargingSessionEntity
import com.privatefix.app.data.local.DiagnosticReportEntity
import com.privatefix.app.data.local.MaintenanceActionEntity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Items 77 and 89: event-type filters and text search combine in the Timeline. */
@RunWith(AndroidJUnit4::class)
class TimelineFilterTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun filtersTimelineByEventKind() {
        showTimeline()

        reveal("Charging session")
        rule.onNodeWithText("Charging session").assertIsDisplayed()

        reveal("Audits")
        rule.onNodeWithText("Audits").performClick()

        reveal("Audit report")
        rule.onNodeWithText("Audit report").assertIsDisplayed()
        rule.onNodeWithText("Charging session").assertDoesNotExist()
        rule.onNodeWithText("Repair action").assertDoesNotExist()

        reveal("All")
        rule.onNodeWithText("All").performClick()
        reveal("Charging session")
        rule.onNodeWithText("Charging session").assertIsDisplayed()
    }

    @Test
    fun searchesEventTitlesAndDetails() {
        showTimeline()

        rule.onNode(hasSetTextAction()).performTextInput("repair")
        reveal("Repair action")
        rule.onNodeWithText("Repair action").assertIsDisplayed()
        rule.onNodeWithText("Charging session").assertDoesNotExist()
        rule.onNodeWithText("Audit report").assertDoesNotExist()

        revealSearchField()
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("healthy")
        reveal("Audit report")
        rule.onNodeWithText("Audit report").assertIsDisplayed()
        rule.onNodeWithText("Repair action").assertDoesNotExist()

        reveal("Clear search")
        rule.onNodeWithText("Clear search").performClick()
        reveal("Charging session")
        rule.onNodeWithText("Charging session").assertIsDisplayed()
        reveal("Repair action")
        rule.onNodeWithText("Repair action").assertIsDisplayed()
    }

    @Test
    fun emptyStateExplainsSearchAndTypeNarrowing() {
        showTimeline()

        rule.onNode(hasSetTextAction()).performTextInput("zzzz-no-such-event")
        reveal("No matching events")
        rule.onNodeWithText("No matching events").assertIsDisplayed()
        rule.onNodeWithText("No saved events match", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Charging session").assertDoesNotExist()

        reveal("Clear search")
        rule.onNodeWithText("Clear search").performClick()
        rule.onNodeWithText("No matching events").assertDoesNotExist()
        reveal("Charging session")
        rule.onNodeWithText("Charging session").assertIsDisplayed()
    }

    @Test
    fun typeFilterAndSearchCombine() {
        showTimeline()

        reveal("Sessions")
        rule.onNodeWithText("Sessions").performClick()
        reveal("Charging session")
        rule.onNodeWithText("Charging session").assertIsDisplayed()

        revealSearchField()
        rule.onNode(hasSetTextAction()).performTextInput("audit")
        reveal("No matching events")
        rule.onNodeWithText("No matching events").assertIsDisplayed()
        rule.onNodeWithText("Charging session").assertDoesNotExist()

        revealSearchField()
        rule.onNode(hasSetTextAction()).performTextClearance()
        reveal("Charging session")
        rule.onNodeWithText("Charging session").assertIsDisplayed()
        rule.onNodeWithText("Audit report").assertDoesNotExist()
        rule.onNodeWithText("Repair action").assertDoesNotExist()
    }

    private fun reveal(text: String) {
        rule.onNodeWithTag("timeline-list").performScrollToNode(hasText(text))
        rule.waitForIdle()
    }

    private fun revealSearchField() {
        rule.onNodeWithTag("timeline-list").performScrollToNode(hasSetTextAction())
        rule.waitForIdle()
    }

    private fun showTimeline() {
        rule.setContent {
            TimelineScreen(
                samples = emptyList(),
                sessions = listOf(
                    ChargingSessionEntity(
                        startedAtMillis = 1_000L,
                        endedAtMillis = 2_000L,
                        startPercentage = 10,
                        endPercentage = 20,
                        durationMillis = 1_000L,
                        source = "USB",
                        averageCurrentMicroAmps = null,
                        minVoltageMillivolts = null,
                        maxVoltageMillivolts = null,
                        averageVoltageMillivolts = null,
                        minTemperatureCelsius = null,
                        maxTemperatureCelsius = null,
                        averagePowerWatts = null,
                        peakPowerWatts = null,
                        observedOnly = false,
                    ),
                ),
                reports = listOf(
                    DiagnosticReportEntity(
                        createdAtMillis = 3_000L,
                        title = "Audit",
                        overallStatus = "HEALTHY",
                        reportJson = "{}",
                        reportText = "healthy",
                    ),
                ),
                actions = listOf(
                    MaintenanceActionEntity(
                        performedAtMillis = 4_000L,
                        actionId = "a1",
                        title = "Repair action",
                        detail = "handled",
                        result = "ok",
                    ),
                ),
            )
        }
        rule.waitForIdle()
    }
}
