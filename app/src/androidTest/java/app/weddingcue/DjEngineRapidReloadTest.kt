package app.weddingcue

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.weddingcue.engine.DeckPlayer
import app.weddingcue.engine.NativeEngineHost
import app.weddingcue.model.DeckId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class DjEngineRapidReloadTest {
    @Test
    fun alternatingLoadsLeaveTheLastTrackAndReleaseFileDescriptors() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val tracks = listOf(
            Track(Uri.fromFile(AndroidTestAssets.copyToCache("loopclick.wav", "reload-loopclick.wav"))),
            Track(Uri.fromFile(AndroidTestAssets.copyToCache("good.mp3", "reload-good.mp3"))),
        )
        val handler = Handler(Looper.getMainLooper())
        val host = NativeEngineHost(context)
        val deck = DeckPlayer(host, DeckId.A, handler, onEnded = {}, onError = {})
        try {
            onMain(handler) {
                deck.prepare(tracks[0].uri)
            }
            waitUntil(30_000) { deck.mediaReady && host.engine.loaded(0) }
            val duration0 = host.engine.duration(0)
            onMain(handler) { deck.player.clearMediaItems() }
            waitUntil(10_000) { !host.engine.loaded(0) }
            onMain(handler) { deck.prepare(tracks[1].uri) }
            waitUntil(30_000) { deck.mediaReady && host.engine.loaded(0) }
            val duration1 = host.engine.duration(0)
            onMain(handler) { deck.player.clearMediaItems() }
            waitUntil(10_000) { !host.engine.loaded(0) }
            assertTrue("tracks must have measurable duration", duration0 > 0.0 && duration1 > 0.0)

            val startFds = openFdCount()
            val random = Random(23)
            var last = 0
            repeat(50) { pass ->
                last = pass % 2
                onMain(handler) { deck.prepare(tracks[last].uri) }
                Thread.sleep(random.nextLong(0, 31))
            }
            val expected = if (last == 0) duration0 else duration1
            waitUntil(60_000) {
                deck.mediaReady && host.engine.loaded(0) &&
                    kotlin.math.abs(host.engine.duration(0) - expected) < 0.05
            }
            assertTrue("deck should be loaded after the last request", host.engine.loaded(0))
            assertEquals(expected, host.engine.duration(0), 0.05)

            onMain(handler) { deck.player.clearMediaItems() }
            waitUntil(10_000) { !host.engine.loaded(0) }
            Thread.sleep(200)
            val endFds = openFdCount()
            assertTrue(
                "open fds after unload $endFds should be within +3 of start $startFds",
                endFds <= startFds + 3,
            )
        } finally {
            onMain(handler) { deck.player.release() }
            host.engine.close()
            tracks.forEach { track -> track.uri.path?.let { File(it).delete() } }
        }
    }

    private data class Track(val uri: Uri)

    private fun openFdCount(): Int = File("/proc/self/fd").list()?.size ?: -1

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out waiting for condition")
    }

    private fun onMain(handler: Handler, block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
            return
        }
        val done = java.util.concurrent.CountDownLatch(1)
        var error: Throwable? = null
        handler.post {
            try {
                block()
            } catch (t: Throwable) {
                error = t
            } finally {
                done.countDown()
            }
        }
        assertTrue(done.await(10, java.util.concurrent.TimeUnit.SECONDS))
        error?.let { throw it }
    }
}
