package com.aurel.home

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class AddonPoolTest {
    @Volatile private var now = 1000L
    private val pool = AddonPool(4) { now }
    @After fun stop() = pool.shutdown()

    @Test fun answersAreKeptForAsLongAsTheySay() {
        val n = AtomicInteger()
        fun ask(fresh: Boolean = false) = pool.answer("k", fresh) { n.incrementAndGet() to 100L }
        assertEquals(1, ask()); assertEquals(1, ask())
        assertEquals(2, ask(fresh = true))
        now += 101
        assertEquals(3, ask())
        assertEquals("not kept at all", 1, pool.answer("z") { 1 to 0L }); assertEquals(2, pool.answer("z") { 2 to 0L })
    }

    @Test fun theSameQuestionIsAskedOnce() {
        val n = AtomicInteger(); val started = CountDownLatch(1); val go = CountDownLatch(1); val got = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val fetch = { started.countDown(); go.await(); n.incrementAndGet() to 100L }
        val a = Thread { got += pool.answer("q") { fetch() } }.apply { start() }
        started.await()
        val b = Thread { got += pool.answer("q") { fetch() } }.apply { start() }
        while (b.state != Thread.State.WAITING) Thread.sleep(1)
        go.countDown(); a.join(); b.join()
        assertEquals(1, n.get()); assertEquals(listOf(1, 1), got)
    }

    @Test fun aFailureIsNotKept() {
        assertThrows(IOException::class.java) { pool.answer<Int>("f") { throw IOException("x") } }
        assertEquals(7, pool.answer("f") { 7 to 0L })
    }

    @Test fun anAddonThatKeepsFailingRests() {
        repeat(3) { assertTrue(pool.rested("a")); runCatching { pool.ask("a") { throw IOException("down") } } }
        assertFalse(pool.rested("a")); assertEquals("down", pool.health("a").error)
        now += 5 * 60_000
        assertTrue(pool.rested("a"))
        runCatching { pool.ask("a") { throw IOException("down") } }
        now += 5 * 60_000
        assertFalse("longer each time", pool.rested("a"))
        now += 5 * 60_000
        pool.ask("a") { 1 }
        assertEquals(0, pool.health("a").fails); assertNull(pool.health("a").error)
    }

    @Test fun slowOnesDoNotHoldUpTheRest() {
        val never = CountDownLatch(1)
        val jobs = listOf(Callable { 1 }, Callable { never.await(); 2 }, Callable { 3 })
        val r = pool.all(jobs, 5000, 1) { it.size >= 2 }
        assertEquals(listOf(1, null, 3), r.map { it.getOrNull() })
        assertEquals("No answer in time", r[1].exceptionOrNull()?.message)
    }
}
