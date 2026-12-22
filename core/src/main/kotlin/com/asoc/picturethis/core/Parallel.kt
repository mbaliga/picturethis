package com.asoc.picturethis.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class RenderCancelled : RuntimeException("cancelled") {
    override fun fillInStackTrace(): Throwable = this
}

/** Lets the caller stop work that is no longer wanted. */
class Cancel {
    @Volatile var stopped = false
        private set
    fun stop() { stopped = true }
    fun check() { if (stopped) throw RenderCancelled() }
}

/** Runs equal slices of work on a few threads. The calling thread takes part. */
object Parallel {
    val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 6)
    private val pool = Executors.newFixedThreadPool(threads) { r ->
        Thread(r, "render").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    fun rows(count: Int, cancel: Cancel? = null, chunk: Int = 16, body: (from: Int, to: Int) -> Unit) {
        if (count <= 0) return
        val chunks = (count + chunk - 1) / chunk
        val next = AtomicInteger()
        val failure = AtomicReference<Throwable>()
        fun work() {
            try {
                while (failure.get() == null) {
                    cancel?.check()
                    val c = next.getAndIncrement()
                    if (c >= chunks) return
                    body(c * chunk, minOf(count, (c + 1) * chunk))
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            }
        }
        val helpers = minOf(threads, chunks) - 1
        if (helpers <= 0) work() else {
            val done = CountDownLatch(helpers)
            repeat(helpers) { pool.execute { try { work() } finally { done.countDown() } } }
            work()
            done.await()
        }
        failure.get()?.let { throw it }
    }
}
