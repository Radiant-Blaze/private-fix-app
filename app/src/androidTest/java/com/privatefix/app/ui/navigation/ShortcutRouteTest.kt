package com.privatefix.app.ui.navigation

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Item 88: every declared destination validates and unknown routes fail closed. */
@RunWith(AndroidJUnit4::class)
class ShortcutRouteTest {

    @Test
    fun everyDestinationRouteResolves() {
        Destination.entries.forEach { destination ->
            assertEquals(destination, Destination.fromRoute(destination.route))
        }
    }

    @Test
    fun reportDetailRouteRequiresIdPrefix() {
        assertEquals(Destination.ReportDetail, Destination.fromRoute("report/42"))
        assertNull(Destination.fromRoute("report/"))
        assertNull(Destination.fromRoute("unknown"))
        assertNull(Destination.fromRoute(null))
    }
}
