package com.coinfolio.portfolio

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable
import java.util.function.Consumer

/** Short disk work for Java screens: [work] runs on the IO pool, [done] on the main thread. */
object Background {
    /** Cancelled with [owner]; then [done] is not called. */
    @JvmStatic fun <T> load(owner: LifecycleOwner, work: Callable<T>, done: Consumer<T>): Job =
        owner.lifecycleScope.launch { done.accept(withContext(Dispatchers.IO) { work.call() }) }
}
