package com.coinfolio.portfolio

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.util.concurrent.Callable
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** Coroutines for the Java screens: background work whose answer comes back on the main thread. */
object Background {
    /** Short disk work on the IO pool. Cancelled with [owner]; then [done] is not called. */
    @JvmStatic fun <T> load(owner: LifecycleOwner, work: Callable<T>, done: Consumer<T>): Job =
        load(owner.lifecycleScope, Dispatchers.IO, work, done)

    /**
     * Short work on [on], answered in [scope], which must dispatch to the main thread. Cancelled with [scope];
     * then [done] is not called.
     */
    @JvmStatic
    fun <T> load(scope: CoroutineScope, on: CoroutineDispatcher, work: Callable<T>, done: Consumer<T>): Job =
        scope.launch { done.accept(withContext(on) { work.call() }) }

    /** Runs [action] on the main thread while [owner] is alive; safe to call from any thread. */
    @JvmStatic fun post(owner: LifecycleOwner, action: Runnable): Job =
        owner.lifecycleScope.launch(Dispatchers.Main) { action.run() }

    /** Stops [job] if there is one; its [done] is then never called. */
    @JvmStatic fun cancel(job: Job?) {
        job?.cancel(null)
    }

    /**
     * Work that lives no longer than [owner] and can be ended sooner with [end]; one task failing does not
     * end the others. Answers come on the main thread.
     */
    @JvmStatic fun scope(owner: LifecycleOwner): CoroutineScope {
        val parent = owner.lifecycleScope.coroutineContext
        return CoroutineScope(parent + SupervisorJob(parent[Job]))
    }

    /** Cancels every task of [scope], if there is one. */
    @JvmStatic fun end(scope: CoroutineScope?) {
        scope?.cancel(null)
    }
}

/**
 * One task at a time, in order, like a single-thread executor: cancelling a task interrupts its
 * thread, and the next task starts only after it has returned. Answers come in the same order.
 */
class SerialWork(base: CoroutineDispatcher) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val lane = base.limitedParallelism(1)

    /**
     * The last task handed over, until it ends: the next one answers only after it has answered or been
     * dropped.
     */
    private val last = AtomicReference<Job?>(null)

    /** [done] gets the result on the main thread, unless the task was cancelled or [owner] destroyed. */
    fun <T> submit(owner: LifecycleOwner, work: Callable<T>, done: Consumer<T>): Job =
        submit(owner.lifecycleScope, work, done)

    /**
     * Same in [scope]; with the application's scope the task outlives the screen that asked for it.
     * [scope] must dispatch to the main thread.
     */
    fun <T> submit(scope: CoroutineScope, work: Callable<T>, done: Consumer<T>): Job {
        var earlier: Job? = null
        val task = scope.launch(start = CoroutineStart.LAZY) {
            val result = runInterruptible(lane) { work.call() }
            // A task that ends before the main thread has finished handing it over is answered at once,
            // ahead of an earlier answer still waiting for the main thread: that one goes first.
            earlier?.join()
            done.accept(result)
        }
        earlier = last.getAndSet(task)
        // Otherwise every task would keep the one before it, and the queue every task it ever had.
        task.invokeOnCompletion {
            earlier = null
            last.compareAndSet(task, null)
        }
        task.start()
        return task
    }

    companion object {
        /** Downloads and disk. */
        @JvmStatic fun io() = SerialWork(Dispatchers.IO)

        /** Calculations. */
        @JvmStatic fun cpu() = SerialWork(Dispatchers.Default)
    }
}
