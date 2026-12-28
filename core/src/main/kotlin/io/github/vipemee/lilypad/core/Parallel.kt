package io.github.vipemee.lilypad.core

import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Asks the server for several things at once: [fetch] runs for up to [parallel] of [items], and [use] gets each
 * of them on the calling thread, in order, with what yields its result or throws what the fetch threw. So only
 * the requests overlap: what is written is still written one step at a time. [use] returns false to leave the
 * rest; nothing more is then asked, nor after it throws.
 */
internal fun <T, R> inOrder(items: List<T>, parallel: Int, fetch: (T) -> R, use: (T, () -> R) -> Boolean) {
    if (parallel <= 1 || items.size <= 1) {
        for (item in items) if (!use(item) { fetch(item) }) return
        return
    }
    val pool = Executors.newFixedThreadPool(minOf(parallel, items.size)) { Thread(it, "fetch").apply { isDaemon = true } }
    try {
        val running = ArrayDeque<Future<R>>()
        var next = 0
        for (item in items) {
            // No more than [parallel] results wait in memory.
            while (next < items.size && running.size < parallel) {
                val asked = items[next++]
                running.add(pool.submit<R> { fetch(asked) })
            }
            val result = running.removeFirst()
            val wanted = use(item) {
                try {
                    result.get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
            }
            if (!wanted) return
        }
    } finally {
        pool.shutdownNow()
    }
}
