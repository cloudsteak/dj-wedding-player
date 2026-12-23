package app.weddingcue

import app.weddingcue.engine.NativeHandleGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class NativeHandleGuardTest {
    @Test
    fun closeWhileAnotherThreadPollsReturnsNeutralAndDoesNotCrash() {
        val guard = NativeHandleGuard(42L)
        val started = CountDownLatch(1)
        val stop = AtomicBoolean(false)
        val crashes = AtomicInteger(0)
        val seen = AtomicLong(-1L)
        val poller = Thread {
            try {
                started.countDown()
                while (!stop.get()) {
                    val value = guard.read(0L) { handle ->
                        Thread.sleep(1)
                        handle
                    }
                    seen.set(value)
                }
                repeat(20) {
                    seen.set(guard.read(0L) { it })
                }
            } catch (_: Throwable) {
                crashes.incrementAndGet()
            }
        }
        poller.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        Thread.sleep(20)
        guard.close { }
        stop.set(true)
        poller.join(5_000)
        assertEquals(0, crashes.get())
        assertEquals(0L, guard.handle)
        assertTrue(guard.closed)
        assertEquals(0L, guard.read(0L) { it })
        assertEquals(0L, seen.get())
    }
}
