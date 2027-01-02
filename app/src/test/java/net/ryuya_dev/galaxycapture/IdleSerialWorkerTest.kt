package net.ryuya_dev.galaxycapture

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.junit.Assert.*
import org.junit.Test

class IdleSerialWorkerTest {
    private class ManualTimer : WorkerTimer {
        class Entry(val callback: Runnable, val token: Any, val delayMillis: Long)

        val entries = mutableListOf<Entry>()

        override fun postDelayed(task: Runnable, token: Any, delayMillis: Long): Boolean {
            entries.add(Entry(task, token, delayMillis))
            return true
        }

        override fun removeCallbacks(task: Runnable, token: Any) {
            entries.removeAll { it.callback === task && it.token === token }
        }

        override fun removeCallbacksAndMessages(token: Any) {
            entries.removeAll { it.token === token }
        }

        fun take(): Runnable = entries.removeAt(0).callback
    }

    @Test
    fun timerWaitsWithoutWorkerAndIdleThreadIsReleasedThenRecreated() {
        val timer = ManualTimer()
        var creations = 0
        val worker = IdleSerialWorker(ReentrantLock(), { false }, timer) {
            creations++
            BackgroundExecutors.serial("IdleSerialWorkerTest", daemon = true, idleMillis = 20L)
        }
        try {
            val first = CountDownLatch(1)
            val second = CountDownLatch(1)
            lateinit var original: Thread
            lateinit var restarted: Thread
            assertEquals(0, creations)
            assertTrue(worker.postDelayed(Runnable {
                original = Thread.currentThread()
                first.countDown()
            }, 4_000L))
            assertEquals(4_000L, timer.entries.single().delayMillis)
            assertEquals(0, creations)
            timer.take().run()
            assertTrue(first.await(5, TimeUnit.SECONDS))
            assertNotSame(Thread.currentThread(), original)
            assertTrue(original.isDaemon)
            original.join(5_000L)
            assertFalse(original.isAlive)
            assertTrue(worker.post {
                restarted = Thread.currentThread()
                second.countDown()
            })
            assertTrue(second.await(5, TimeUnit.SECONDS))
            assertNotSame(original, restarted)
            assertEquals(1, creations)
        } finally {
            worker.shutdown()
        }
    }

    @Test
    fun activeTaskExcludesPauseAndQueuedTasksKeepOrder() {
        val tasks = ReentrantLock()
        val worker = IdleSerialWorker(tasks, { false }, ManualTimer())
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val order = mutableListOf<Int>()
        try {
            assertTrue(worker.post {
                entered.countDown()
                if (release.await(5, TimeUnit.SECONDS)) order.add(0)
            })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            if (tasks.tryLock()) {
                tasks.unlock()
                fail("Worker did not hold the pause lock")
            }
            for (index in 1..10) assertTrue(worker.post { order.add(index) })
            assertTrue(worker.post { finished.countDown() })
            release.countDown()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals((0..10).toList(), order)
        } finally {
            release.countDown()
            worker.shutdown()
        }
    }

    @Test
    fun removingCallbackCancelsTimersAndQueuedCopiesEvenDuringHandoff() {
        val tasks = ReentrantLock()
        val timer = ManualTimer()
        val worker = IdleSerialWorker(tasks, { false }, timer)
        val calls = mutableListOf<String>()
        val cancelled = Runnable { calls.add("cancelled") }
        val finished = CountDownLatch(1)
        try {
            tasks.withLock {
                assertTrue(worker.post(cancelled))
                repeat(3) { assertTrue(worker.postDelayed(cancelled, 50L)) }
                timer.take().run()
                // 既にタイマー側が取り出し、まだワーカーに渡していない通知も取り消す。
                val late = timer.take()
                assertTrue(worker.postDelayed(Runnable { calls.add("retained") }, 50L))
                worker.removeCallbacks(cancelled)
                assertEquals(1, timer.entries.size)
                late.run()
                timer.take().run()
                assertTrue(worker.post { finished.countDown() })
            }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("retained"), calls)
        } finally {
            worker.shutdown()
        }
    }

    @Test
    fun retirementDuringPauseRejectsPostsAndSkipsPreviouslyAcceptedWork() {
        val tasks = ReentrantLock()
        val retired = AtomicBoolean(false)
        val timer = ManualTimer()
        val pool = BackgroundExecutors.serial("WorkerRetirementTest", daemon = true)
        val worker = IdleSerialWorker(tasks, retired::get, timer) { pool }
        val ran = AtomicBoolean(false)
        val task = Runnable { ran.set(true) }
        try {
            tasks.withLock {
                assertTrue(worker.post(task))
                assertTrue(worker.postDelayed(task, 10L))
                retired.set(true)
            }
            timer.take().run()
            assertFalse(worker.post(task))
            assertFalse(worker.postDelayed(task, 10L))
            // 退役判定を通らない監視用の処理を最後に入れ、待機分の処理完了を確認する。
            pool.submit(Runnable {}).get(5, TimeUnit.SECONDS)
            assertFalse(ran.get())
        } finally {
            worker.shutdown()
        }
    }

    @Test
    fun clearingAndShutdownOnlyCancelOwnedWorkAndShutdownIsFinal() {
        val timer = ManualTimer()
        val tasks = ReentrantLock()
        val pools = mutableListOf<ThreadPoolExecutor>()
        val first = IdleSerialWorker(tasks, { false }, timer) {
            BackgroundExecutors.serial("WorkerShutdownTest", daemon = true).also { pools.add(it) }
        }
        val other = IdleSerialWorker(ReentrantLock(), { false }, timer)
        val ran = AtomicBoolean(false)
        val task = Runnable { ran.set(true) }
        val finished = CountDownLatch(1)
        try {
            tasks.withLock {
                assertTrue(first.post(task))
                assertTrue(first.postDelayed(task, 20L))
                assertTrue(other.postDelayed(Runnable { finished.countDown() }, 20L))
                val otherToken = timer.entries.last().token
                assertNotSame(timer.entries.first().token, otherToken)
                first.removeCallbacksAndMessages(null)
                assertSame(otherToken, timer.entries.single().token)
                assertTrue(first.postDelayed(task, 20L))
                assertTrue(first.post(task))
                first.shutdown()
                first.shutdown()
                assertSame(otherToken, timer.entries.single().token)
                assertFalse(first.post(task))
                assertFalse(first.postDelayed(task, 20L))
            }
            timer.take().run()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(2, pools.size)
            for (pool in pools) assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
            assertFalse(ran.get())
        } finally {
            first.shutdown()
            other.shutdown()
        }
    }
}
