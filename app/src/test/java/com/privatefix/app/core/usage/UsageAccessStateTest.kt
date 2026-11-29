package com.privatefix.app.core.usage

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageAccessStateTest {

    // AppOpsManager mode constants: allowed 0, ignored 1, errored 2, default 3.
    @Test
    fun appOpsModesMapToExplicitStates() {
        assertEquals(UsageAccessState.GRANTED, UsageAccess.stateForMode(0))
        assertEquals(UsageAccessState.DENIED, UsageAccess.stateForMode(1))
        assertEquals(UsageAccessState.DENIED, UsageAccess.stateForMode(2))
        assertEquals(UsageAccessState.NOT_SET, UsageAccess.stateForMode(3))
    }

    @Test
    fun missingOrUnknownModeIsNeverTreatedAsGranted() {
        assertEquals(UsageAccessState.UNKNOWN, UsageAccess.stateForMode(null))
        assertEquals(UsageAccessState.UNKNOWN, UsageAccess.stateForMode(99))
    }
}
