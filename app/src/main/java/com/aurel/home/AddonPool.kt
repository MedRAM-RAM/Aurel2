package com.aurel.home

import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * How requests to addons run: many at once, the same question asked once, answers kept for as long as they
 * are good, and an addon that keeps failing left alone for a while. No Android and no network in here (unit tested).
 */
class AddonPool(threads: Int = 12, private val clock: () -> Long = System::currentTimeMillis) {
    private val pool = ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }

    fun shutdown() { pool.shutdownNow() }

    // --- answers -------------------------------------------------------------------------------

    private class Kept(val until: Long, val value: Any)
    private val kept = object : LinkedHashMap<String, Kept>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>?) = size > MAX_KEPT
    }
    private val running = ConcurrentHashMap<String, FutureTask<Any>>()

    /**
     * The answer for [key]: a kept one that is still good, the one another thread is already fetching, or a new
     * one from [fetch], which says for how long (ms) it may be kept. With [fresh] a kept answer is not used.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> answer(key: String, fresh: Boolean = false, fetch: () -> Pair<T, Long>): T {
        if (!fresh) synchronized(kept) { kept[key] }?.takeIf { it.until > clock() }?.let { return it.value as T }
        val mine = FutureTask<Any> {
            val (value, ms) = fetch()
            if (ms > 0) synchronized(kept) { kept[key] = Kept(clock() + ms, value) }
            value
        }
        val task = running.putIfAbsent(key, mine) ?: mine.also { try { it.run() } finally { running.remove(key, it) } }
        try { return task.get() as T } catch (e: ExecutionException) { throw e.cause ?: e }
    }


    // --- health --------------------------------------------------------------------------------

    data class Health(val fails: Int = 0, val until: Long = 0, val error: String? = null, val ms: Long = 0)
    private val health = ConcurrentHashMap<String, Health>()

    fun health(addon: String): Health = health[addon] ?: Health()

    /** False while an addon that failed [MAX_FAILS] times in a row is left alone: five minutes, then doubling up to an hour. */
    fun rested(addon: String) = health(addon).until <= clock()

    /** Asks every addon again: their failures were the network's. */
    fun forgive() = health.clear()

    /** Runs one request to [addon] and records how it went. */
    fun <T> ask(addon: String, block: () -> T): T {
        val start = clock()
        try {
            val out = block()
            health[addon] = Health(ms = clock() - start)
            return out
        } catch (e: InterruptedException) { throw e } catch (e: java.io.InterruptedIOException) {
            // Its own timeout counts; being told to stop because others were quicker does not.
            if (e is java.net.SocketTimeoutException) failed(addon, e)
            throw e
        } catch (e: Exception) { failed(addon, e); throw e }
    }

    private fun failed(addon: String, e: Exception) {
        health.compute(addon) { _, old ->
            val fails = (old?.fails ?: 0) + 1
            Health(fails, if (fails >= MAX_FAILS) clock() + minOf(60L, 5L shl minOf(4, fails - MAX_FAILS)) * 60_000 else 0, e.message ?: e.javaClass.simpleName, old?.ms ?: 0)
        }
    }

    // --- many at once ---------------------------------------------------------------------------

    /**
     * Runs [jobs] together and gives each one's result, in order. After [timeoutMs] the ones still running are
     * stopped; with [enough], also as soon as [softMs] have passed and [enough] says the results so far will do.
     */
    fun <T> all(jobs: List<Callable<T>>, timeoutMs: Long, softMs: Long = timeoutMs, enough: (List<T>) -> Boolean = { false }): List<Result<T>> {
        if (jobs.isEmpty()) return emptyList()
        if (jobs.size == 1) return listOf(finish(pool.submit(jobs[0]), timeoutMs))
        val futures = jobs.map { pool.submit(it) }
        val start = System.nanoTime()
        fun passed() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        while (futures.any { !it.isDone } && passed() < timeoutMs) {
            if (passed() >= softMs && enough(futures.filter { it.isDone }.mapNotNull { f -> runCatching { f.get() }.getOrNull() })) break
            val next = futures.first { !it.isDone }
            runCatching { next.get(minOf(100, maxOf(1, timeoutMs - passed())), TimeUnit.MILLISECONDS) }
        }
        return futures.map { finish(it, 0) }
    }

    private fun <T> finish(f: Future<T>, waitMs: Long): Result<T> = runCatching {
        try { f.get(waitMs, TimeUnit.MILLISECONDS) }
        catch (e: ExecutionException) { throw e.cause ?: e }
        catch (_: java.util.concurrent.TimeoutException) { f.cancel(true); throw IOException("No answer in time") }
    }

    companion object {
        const val MAX_FAILS = 3
        private const val MAX_KEPT = 300
    }
}
