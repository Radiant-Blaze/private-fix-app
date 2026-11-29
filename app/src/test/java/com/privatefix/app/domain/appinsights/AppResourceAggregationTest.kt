package com.privatefix.app.domain.appinsights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppResourceAggregationTest {

    @Test
    fun packagesSharingAUidBecomeOneGroupWithEveryPackageListed() {
        val packages = listOf(
            LauncherPackage("com.example.zeta", "Zeta", 10_100),
            LauncherPackage("com.example.alpha", "Alpha", 10_100),
            LauncherPackage("com.example.solo", "Solo", 10_200),
        )

        val groups = AppResourceAggregation.groupByUid(packages)

        assertEquals(2, groups.size)
        val shared = groups.first { it.uid == 10_100 }
        assertTrue(shared.isSharedUid)
        assertEquals(listOf("Alpha", "Zeta"), shared.packages.map { it.label })
        assertEquals(
            listOf("com.example.alpha", "com.example.zeta"),
            shared.packageNames,
        )
        assertEquals("Alpha", shared.label)

        val solo = groups.first { it.uid == 10_200 }
        assertFalse(solo.isSharedUid)
        assertEquals(listOf("com.example.solo"), solo.packageNames)
    }

    @Test
    fun groupingIsDeterministicAndDeduplicatesRepeatedPackages() {
        val packages = listOf(
            LauncherPackage("com.example.b", "Beta", 20_000),
            LauncherPackage("com.example.a", "Alpha", 20_000),
            LauncherPackage("com.example.a", "Alpha", 20_000),
            LauncherPackage("com.example.c", "Gamma", 10_000),
        )

        val first = AppResourceAggregation.groupByUid(packages)
        val second = AppResourceAggregation.groupByUid(packages)

        assertEquals(first, second)
        assertEquals(2, first.size)
        assertEquals(listOf("Alpha", "Gamma"), first.map { it.label })
        assertEquals(
            listOf("com.example.a", "com.example.b"),
            first.first { it.uid == 20_000 }.packageNames,
        )
    }

    @Test
    fun emptyInputProducesNoGroups() {
        assertTrue(AppResourceAggregation.groupByUid(emptyList()).isEmpty())
    }
}
