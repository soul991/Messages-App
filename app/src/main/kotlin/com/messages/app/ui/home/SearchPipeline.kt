package com.messages.app.ui.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transformLatest

internal data class SearchQuery(
    val keywords: List<String>,
    val label: String?,
    val retryToken: Long = 0L,
)

internal sealed interface SearchPhase<out T> {
    data object Empty : SearchPhase<Nothing>
    data class Loading(val query: SearchQuery) : SearchPhase<Nothing>
    data class Ready<T>(val result: T) : SearchPhase<T>
    data class Failed(val query: SearchQuery) : SearchPhase<Nothing>
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> Flow<SearchQuery>.searchPhases(
    search: suspend (SearchQuery) -> T,
): Flow<SearchPhase<T>> = transformLatest { query ->
    if (query.keywords.isEmpty()) {
        emit(SearchPhase.Empty)
    } else {
        emit(SearchPhase.Loading(query))
        try {
            emit(SearchPhase.Ready(search(query)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(SearchPhase.Failed(query))
        }
    }
}
