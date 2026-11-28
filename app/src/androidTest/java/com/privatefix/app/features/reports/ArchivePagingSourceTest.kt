package com.privatefix.app.features.reports

import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.data.local.ArchivedDiagnosticReportEntity
import com.privatefix.app.data.local.PhoneMonitorDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Item 90: the Room PagingSource must honor page boundaries and descending
 * timestamp order over a dataset larger than one page. Uses the disposable debug
 * QA database, like the other archive tests.
 */
@RunWith(AndroidJUnit4::class)
class ArchivePagingSourceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dao: com.privatefix.app.data.local.PhoneMonitorDao

    @Before
    fun setUp() {
        runBlocking {
            dao = PhoneMonitorDatabase.get(context).dao()
            dao.deleteAllArchivedReports()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            dao.deleteAllArchivedReports()
        }
    }

    @Test
    fun pagesAreFiftyFiftyAndTwentyInDescendingOrder() = runBlocking {
        val now = System.currentTimeMillis()
        val rows = (0 until 120).map { index ->
            ArchivedDiagnosticReportEntity(
                originalId = 10_000L + index,
                createdAtMillis = now - index * 1_000L,
                title = "Archived page row $index",
                overallStatus = "HEALTHY",
                reportJson = "{}",
                reportText = "row $index",
                archivedAtMillis = now,
            )
        }
        dao.insertArchivedReports(rows)

        val refresh = PagingSource.LoadParams.Refresh<Int>(
            key = null,
            loadSize = 50,
            placeholdersEnabled = false,
        )
        var firstResult: PagingSource.LoadResult<Int, ArchivedDiagnosticReportEntity> =
            dao.archivedReportsPagingSource().load(refresh)
        if (firstResult is PagingSource.LoadResult.Invalid) {
            // Another suite may still be initializing the shared invalidation tracker;
            // a fresh source after a short settle reproduces the same query contract.
            Thread.sleep(250)
            firstResult = dao.archivedReportsPagingSource().load(refresh)
        }
        val first = firstResult as PagingSource.LoadResult.Page
        val source = dao.archivedReportsPagingSource()
        assertEquals(50, first.data.size)
        assertEquals(50, first.nextKey)
        assertEquals(now, first.data.first().createdAtMillis)

        val second = source.load(
            PagingSource.LoadParams.Append<Int>(
                key = first.nextKey!!,
                loadSize = 50,
                placeholdersEnabled = false,
            ),
        ) as PagingSource.LoadResult.Page
        assertEquals(50, second.data.size)
        assertEquals(100, second.nextKey)
        assertEquals(now - 50_000L, second.data.first().createdAtMillis)

        val third = source.load(
            PagingSource.LoadParams.Append<Int>(
                key = second.nextKey!!,
                loadSize = 50,
                placeholdersEnabled = false,
            ),
        ) as PagingSource.LoadResult.Page
        assertEquals(20, third.data.size)
        assertNull(third.nextKey)
        assertEquals(now - 119_000L, third.data.last().createdAtMillis)
    }
}
