package com.redento.data

import kotlinx.coroutines.*

/** A tap can take over an in-flight preload when the previous screen leaves composition. */
internal class SharedResolution<T>(
    private val scope: CoroutineScope,
    private val graceMs: Long = 1200L
) {
    private class Entry<T>(val work: Deferred<T>, var clients: Int = 0, var cleanup: Job? = null)
    private val pending = mutableMapOf<String,Entry<T>>()

    suspend fun resolve(key: String, load: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        val entry = synchronized(pending) {
            pending.getOrPut(key) {
                Entry(scope.async(start = CoroutineStart.LAZY) { load() })
            }.also {
                it.clients++
                it.cleanup?.cancel()
                it.cleanup = null
            }
        }
        try {
            return entry.work.await()
        } finally {
            synchronized(pending) {
                entry.clients--
                if (entry.clients == 0) {
                    if (entry.work.isCompleted) pending.remove(key)
                    else entry.cleanup = scope.launch {
                        delay(graceMs)
                        synchronized(pending) {
                            if (pending[key] === entry && entry.clients == 0 && entry.cleanup === coroutineContext.job) {
                                pending.remove(key)
                                entry.work.cancel()
                            }
                        }
                    }
                }
            }
        }
    }
}
