package com.privatefix.app.core.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonitorBootPolicyTest {

    @Test
    fun bootAndUpdateActionsAreHandled() {
        assertTrue(MonitorBootPolicy.isHandledAction(MonitorBootPolicy.ACTION_BOOT_COMPLETED))
        assertTrue(MonitorBootPolicy.isHandledAction(MonitorBootPolicy.ACTION_QUICKBOOT_POWERON))
        assertTrue(
            MonitorBootPolicy.isHandledAction(MonitorBootPolicy.ACTION_HTC_QUICKBOOT_POWERON),
        )
        assertTrue(MonitorBootPolicy.isHandledAction(MonitorBootPolicy.ACTION_MY_PACKAGE_REPLACED))
        assertFalse(MonitorBootPolicy.isHandledAction("android.intent.action.PACKAGE_REPLACED"))
        assertFalse(MonitorBootPolicy.isHandledAction(null))
    }

    @Test
    fun startsOnlyWhenMonitorIsEnabledAndNotificationsAllowed() {
        val action = MonitorBootPolicy.ACTION_BOOT_COMPLETED
        assertTrue(MonitorBootPolicy.shouldStart(action, monitorEnabled = true, canPostNotifications = true))
        assertFalse(MonitorBootPolicy.shouldStart(action, monitorEnabled = false, canPostNotifications = true))
        assertFalse(MonitorBootPolicy.shouldStart(action, monitorEnabled = true, canPostNotifications = false))
        assertFalse(MonitorBootPolicy.shouldStart(null, monitorEnabled = true, canPostNotifications = true))
    }

    @Test
    fun unrelatedActionNeverStartsMonitor() {
        assertFalse(
            MonitorBootPolicy.shouldStart(
                "android.intent.action.PACKAGE_REPLACED",
                monitorEnabled = true,
                canPostNotifications = true,
            ),
        )
    }
}
