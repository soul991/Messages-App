package com.messages.app.ui.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchPipelineTest {
    @Test
    fun emptyQueryDoesNotSearch() = runTest {
        var calls = 0
        val phases = flowOf(SearchQuery(emptyList(), null)).searchPhases {
            calls++
            "unexpected"
        }.toList()
        assertEquals(listOf(SearchPhase.Empty), phases)
        assertEquals(0, calls)
    }

    @Test
    fun retryRunsTheSameQueryAfterFailure() = runTest {
        val first = SearchQuery(listOf("parcel"), null)
        val requests = MutableStateFlow(first)
        val phases = mutableListOf<SearchPhase<String>>()
        var calls = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            requests.searchPhases {
                calls++
                if (calls == 1) error("invented failure")
                "found"
            }.collect { phases.add(it) }
        }
        runCurrent()
        requests.value = first.copy(retryToken = 1)
        runCurrent()
        assertEquals(
            listOf(SearchPhase.Loading(first), SearchPhase.Failed(first),
                SearchPhase.Loading(first.copy(retryToken = 1)), SearchPhase.Ready("found")),
            phases,
        )
        assertEquals(2, calls)
    }

    @Test
    fun newerQueryCancelsOlderWork() = runTest {
        val old = SearchQuery(listOf("old"), null)
        val next = SearchQuery(listOf("new"), null)
        val requests = MutableStateFlow(old)
        val phases = mutableListOf<SearchPhase<String>>()
        var oldCancelled = false
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            requests.searchPhases { query ->
                if (query == old) {
                    try { delay(1000) } finally { oldCancelled = true }
                }
                query.keywords.single()
            }.collect { phases.add(it) }
        }
        runCurrent()
        requests.value = next
        runCurrent()
        assertTrue(oldCancelled)
        assertTrue(phases.contains(SearchPhase.Loading(next)))
        assertTrue(phases.contains(SearchPhase.Ready("new")))
        assertFalse(phases.contains(SearchPhase.Ready("old")))
        assertFalse(phases.any { it is SearchPhase.Failed })
    }
}
