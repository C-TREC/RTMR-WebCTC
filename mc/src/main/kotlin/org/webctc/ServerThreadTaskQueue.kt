package org.webctc

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentLinkedQueue

/** Bridges short Ktor actions onto the Minecraft server thread. */
object ServerThreadTaskQueue {
    private val tasks = ConcurrentLinkedQueue<() -> Unit>()

    suspend fun <T> call(block: () -> T): T {
        val result = CompletableDeferred<T>()
        tasks.add {
            try {
                result.complete(block())
            } catch (error: Throwable) {
                result.completeExceptionally(error)
            }
        }
        return result.await()
    }

    fun drain() {
        while (true) {
            val task = tasks.poll() ?: return
            task()
        }
    }
}
