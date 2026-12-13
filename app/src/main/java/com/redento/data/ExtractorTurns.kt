package com.redento.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A queued update gets the next turn after the active download. Searches use the reader lock separately. */
internal class ExtractorTurns {
    private val turns = Mutex()
    suspend fun <T> run(work: suspend () -> T): T = turns.withLock { work() }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun prepareAfterCooldown(pauseUntil: StateFlow<Long>, prepare: suspend () -> Unit) {
    pauseUntil.mapLatest { deadline ->
        delay((deadline - System.currentTimeMillis()).coerceAtLeast(0))
        prepare()
    }.first()
}
