package app.weddingcue

import app.weddingcue.engine.DeckLoadSession
import app.weddingcue.engine.DeckNativePort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class DeckLoadSessionTest {
    @Test
    fun slowLoadAThenFastLoadBKeepsBAndClosesAOnlyAfterBIsIn() {
        val env = Env()
        val aStarted = CountDownLatch(1)
        val releaseA = CountDownLatch(1)
        val bDone = CountDownLatch(1)
        val aSuccess = AtomicInteger(0)
        val bSuccess = AtomicInteger(0)
        val aTrack = FakeTrack("A") { env.port.loadedId }
        val bTrack = FakeTrack("B") { env.port.loadedId }

        env.session.requestLoad(
            openAndLoad = {
                aStarted.countDown()
                assertTrue(releaseA.await(5, TimeUnit.SECONDS))
                env.port.load("A", aTrack)
                aTrack
            },
            onSuccess = { aSuccess.incrementAndGet() },
            onFailure = { error("A should not fail") },
        )
        assertTrue(aStarted.await(5, TimeUnit.SECONDS))
        env.session.requestLoad(
            openAndLoad = {
                env.port.load("B", bTrack)
                bTrack
            },
            onSuccess = {
                bSuccess.incrementAndGet()
                bDone.countDown()
            },
            onFailure = { error("B should not fail") },
        )
        assertFalse("A must stay open while the engine still has A", aTrack.closed)
        releaseA.countDown()
        assertTrue(bDone.await(5, TimeUnit.SECONDS))
        env.awaitIdle()

        assertEquals("B", env.port.loadedId)
        assertEquals(0, aSuccess.get())
        assertEquals(1, bSuccess.get())
        assertTrue(aTrack.closed)
        assertEquals("B", aTrack.engineIdWhenClosed)
        assertFalse(bTrack.closed)
        env.shutdown()
    }

    @Test
    fun threeQuickLoadsSkipBAndFinishOnC() {
        val env = Env()
        val aStarted = CountDownLatch(1)
        val releaseA = CountDownLatch(1)
        val cDone = CountDownLatch(1)
        val successes = AtomicReference("")
        val aTrack = FakeTrack("A")
        val bTrack = FakeTrack("B")
        val cTrack = FakeTrack("C")
        val bOpened = AtomicInteger(0)

        env.session.requestLoad(
            openAndLoad = {
                aStarted.countDown()
                assertTrue(releaseA.await(5, TimeUnit.SECONDS))
                env.port.load("A", aTrack)
                aTrack
            },
            onSuccess = { successes.set(successes.get() + "A") },
            onFailure = { error("A should not fail") },
        )
        assertTrue(aStarted.await(5, TimeUnit.SECONDS))
        env.session.requestLoad(
            openAndLoad = {
                bOpened.incrementAndGet()
                env.port.load("B", bTrack)
                bTrack
            },
            onSuccess = { successes.set(successes.get() + "B") },
            onFailure = { error("B should not fail") },
        )
        env.session.requestLoad(
            openAndLoad = {
                env.port.load("C", cTrack)
                cTrack
            },
            onSuccess = {
                successes.set(successes.get() + "C")
                cDone.countDown()
            },
            onFailure = { error("C should not fail") },
        )
        releaseA.countDown()
        assertTrue(cDone.await(5, TimeUnit.SECONDS))
        env.awaitIdle()

        assertEquals(0, bOpened.get())
        assertEquals("C", env.port.loadedId)
        assertEquals("C", successes.get())
        assertTrue(aTrack.closed)
        assertFalse(bTrack.closed)
        assertFalse(cTrack.closed)
        env.shutdown()
    }

    @Test
    fun unloadDuringInFlightLoadEndsUnloadedAndClosesFd() {
        val env = Env()
        val aStarted = CountDownLatch(1)
        val releaseA = CountDownLatch(1)
        val unloaded = CountDownLatch(1)
        val aSuccess = AtomicInteger(0)
        val aTrack = FakeTrack("A")

        env.session.requestLoad(
            openAndLoad = {
                aStarted.countDown()
                assertTrue(releaseA.await(5, TimeUnit.SECONDS))
                env.port.load("A", aTrack)
                aTrack
            },
            onSuccess = { aSuccess.incrementAndGet() },
            onFailure = { error("A should not fail") },
        )
        assertTrue(aStarted.await(5, TimeUnit.SECONDS))
        env.session.requestUnload { unloaded.countDown() }
        releaseA.countDown()
        assertTrue(unloaded.await(5, TimeUnit.SECONDS))
        env.awaitIdle()

        assertEquals(0, aSuccess.get())
        assertNull(env.port.loadedId)
        assertFalse(env.port.loaded(0))
        assertTrue(aTrack.closed)
        env.shutdown()
    }

    @Test
    fun failingLoadReportsOnceAndMatchesEngineState() {
        val env = Env()
        val failed = CountDownLatch(1)
        val errors = AtomicInteger(0)
        val engineLoaded = AtomicReference<Boolean?>(null)

        env.port.failNext = true
        env.port.leaveLoadedOnFailure = false
        env.session.requestLoad(
            openAndLoad = { env.port.loadOrThrow("bad") },
            onSuccess = { error("load should fail") },
            onFailure = { stillLoaded ->
                errors.incrementAndGet()
                engineLoaded.set(stillLoaded)
                failed.countDown()
            },
        )
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        env.awaitIdle()

        assertEquals(1, errors.get())
        assertEquals(false, engineLoaded.get())
        assertFalse(env.port.loaded(0))
        assertNull(env.session.heldTrack())
        env.shutdown()
    }

    @Test
    fun failingLoadThatLeavesPreviousTrackKeepsFdAndReportsEngineLoaded() {
        val env = Env()
        val firstDone = CountDownLatch(1)
        val failed = CountDownLatch(1)
        val aTrack = FakeTrack("A")
        val engineLoaded = AtomicReference<Boolean?>(null)

        env.session.requestLoad(
            openAndLoad = {
                env.port.load("A", aTrack)
                aTrack
            },
            onSuccess = { firstDone.countDown() },
            onFailure = { error("A should load") },
        )
        assertTrue(firstDone.await(5, TimeUnit.SECONDS))

        env.port.failNext = true
        env.port.leaveLoadedOnFailure = true
        env.session.requestLoad(
            openAndLoad = { env.port.loadOrThrow("bad") },
            onSuccess = { error("second load should fail") },
            onFailure = { stillLoaded ->
                engineLoaded.set(stillLoaded)
                failed.countDown()
            },
        )
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        env.awaitIdle()

        assertEquals(true, engineLoaded.get())
        assertEquals("A", env.port.loadedId)
        assertFalse(aTrack.closed)
        env.shutdown()
    }

    private class Env {
        val port = FakePort()
        private val executor = Executors.newSingleThreadExecutor()
        val session = DeckLoadSession(
            deck = 0,
            port = port,
            executor = executor,
            postToMain = { it.run() },
        )

        fun awaitIdle() {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!session.isIdle() && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            assertTrue(session.isIdle())
        }

        fun shutdown() {
            executor.shutdownNow()
        }
    }

    private class FakeTrack(
        val id: String,
        private val engineId: () -> String? = { null },
    ) : AutoCloseable {
        @Volatile var closed = false
            private set
        @Volatile var engineIdWhenClosed: String? = null
            private set

        override fun close() {
            engineIdWhenClosed = engineId()
            closed = true
        }
    }

    private class FakePort : DeckNativePort {
        @Volatile var loadedId: String? = null
        @Volatile var failNext = false
        @Volatile var leaveLoadedOnFailure = false
        private var current: FakeTrack? = null

        fun load(id: String, track: FakeTrack) {
            loadedId = id
            current = track
        }

        fun loadOrThrow(id: String): FakeTrack {
            if (failNext) {
                failNext = false
                if (!leaveLoadedOnFailure) {
                    loadedId = null
                    current = null
                }
                error("load $id failed")
            }
            val track = FakeTrack(id)
            load(id, track)
            return track
        }

        override fun unload(deck: Int) {
            loadedId = null
            current = null
        }

        override fun loaded(deck: Int): Boolean = loadedId != null
    }
}
