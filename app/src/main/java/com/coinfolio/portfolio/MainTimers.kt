package com.coinfolio.portfolio

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Delayed and posted work on the main thread, as coroutines in a scope that ends with [parent]
 * (the activity's lifecycleScope) or with [close]: whatever still waits is dropped then, with no
 * Handler callbacks to remove by hand.
 *
 * The dispatcher is a plain main-thread Handler, so the work keeps its old place in the queue:
 * it waits for a frame being drawn, as the Handler's messages did. Dispatchers.Main sends
 * asynchronous messages, which would run before that frame.
 */
class MainTimers(private val parent: CoroutineScope) {
    constructor(owner: LifecycleOwner) : this(owner.lifecycleScope)

    /** Work of an owner without a lifecycle (the logo loader): it ends with [close]. */
    constructor() : this(CoroutineScope(SupervisorJob()))

    private val queue = Handler(Looper.getMainLooper())
    private val main = queue.asCoroutineDispatcher("screen timers")

    /** A failure stops the app from the main thread, as it did from a Handler callback. */
    private val failures = CoroutineExceptionHandler { _, failure -> queue.post { throw failure } }

    @Volatile private var scope = child()

    @Volatile private var closed = false

    private fun child(): CoroutineScope {
        val context = parent.coroutineContext
        return CoroutineScope(context + SupervisorJob(context[Job]) + main + failures)
    }

    /** Runs [action] on the main thread after what is already queued, as Handler.post did. */
    fun post(action: Runnable) {
        scope.launch { action.run() }
    }

    /** A timer for [action]: each schedule replaces the run still waiting. */
    fun timer(action: Runnable) = MainTimer(this, action)

    /**
     * Runs [action] [delayMillis] from now. The wait starts at once, as with postDelayed, not
     * after a trip through the queue; a delay of zero is a post.
     */
    fun later(delayMillis: Long, action: Runnable): Job {
        val start = if (delayMillis > 0) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT
        return scope.launch(start = start) {
            delay(delayMillis)
            action.run()
        }
    }

    /** Drops everything still waiting; later work runs as usual. */
    fun cancelAll() {
        scope.cancel()
        if (!closed) scope = child()
    }

    /** Drops everything still waiting and everything asked for later: the owner is gone. */
    fun close() {
        closed = true
        scope.cancel()
    }
}

/** One delayed action of [MainTimers]: scheduling again replaces the run still waiting. */
class MainTimer internal constructor(private val timers: MainTimers, private val action: Runnable) {
    private var job: Job? = null

    /** Runs the action [delayMillis] from now (0: after what is already queued). */
    fun schedule(delayMillis: Long) {
        job?.cancel()
        job = timers.later(delayMillis, action)
    }

    /** Drops the run still waiting, if any. */
    fun cancel() {
        job?.cancel()
        job = null
    }
}
