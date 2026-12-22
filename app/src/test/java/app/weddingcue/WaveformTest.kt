package app.weddingcue

import app.weddingcue.engine.BandSplit
import app.weddingcue.engine.WaveformAnalysis
import app.weddingcue.engine.WaveformBuckets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class WaveformTest {
    @Test
    fun clickLandsInTheBucketOfItsSampleIndex() {
        val rate = 44_100
        val click = 1_234_567
        val perBucket = rate / 150
        val buckets = WaveformBuckets(rate)
        val total = ((click / perBucket) + 1) * perBucket
        for (index in 0 until total) {
            val sample = if (index == click) 1f else 0f
            buckets.push(sample, sample, 0f, 0f)
        }
        val data = buckets.finish()
        var loudest = 0
        for (index in 1 until data.bucketCount(0)) {
            if (data.peak(0, index) > data.peak(0, loudest)) loudest = index
        }
        assertEquals(click / perBucket, WaveformAnalysis.bucketOf(click.toLong(), rate))
        assertEquals(click / perBucket, loudest)
    }

    @Test
    fun bandSplitPutsEachSineInItsBand() {
        assertDominant(60.0, Band.LOW)
        assertDominant(1_000.0, Band.MID)
        assertDominant(8_000.0, Band.HIGH)
    }

    @Test
    fun fileRoundTripKeepsLevelsAndOldBytesAreRejected() {
        val buckets = WaveformBuckets(44_100)
        repeat(44_100) { index ->
            val sample = if (index % 294 == 0) 0.8f else 0.05f
            buckets.push(sample, sample * 0.5f, sample * 0.2f, sample * 0.1f)
        }
        val data = buckets.finish()
        val encoded = WaveformAnalysis.encode(data)
        val decoded = WaveformAnalysis.decode(encoded)
        assertNotNull(decoded)
        assertEquals(data.sampleRate, decoded!!.sampleRate)
        assertEquals(data.samplesPerBucket, decoded.samplesPerBucket)
        assertEquals(data.levels.size, decoded.levels.size)
        data.levels.forEachIndexed { level, bytes ->
            assertTrue(bytes.contentEquals(decoded.levels[level]))
        }
        assertNull(WaveformAnalysis.decode(ByteArray(64) { it.toByte() }))
        assertNull(WaveformAnalysis.decode(byteArrayOf(1, 2, 3, 4)))

        val values = FloatArray(400) { 0.5f }
        values[0] = 0.25f
        val bytes = WaveformAnalysis.quantize(values)
        val quiet = (bytes[0].toInt() and 0xFF) / 255f
        val loud = (bytes[1].toInt() and 0xFF) / 255f
        assertEquals(0.5, (quiet * quiet).toDouble(), 0.02)
        assertEquals(1.0, (loud * loud).toDouble(), 0.02)
    }

    @Test
    fun mipmapLevelIsTheMaxOfEachPair() {
        val frames = 2_500
        val level = ByteArray(frames * 4)
        for (frame in 0 until frames) {
            for (channel in 0 until 4) {
                level[frame * 4 + channel] = ((frame + channel * 17) and 0xFF).toByte()
            }
        }
        val down = WaveformAnalysis.downsample(level)
        val nextFrames = (frames + 1) / 2
        assertEquals(nextFrames * 4, down.size)
        for (frame in 0 until nextFrames) {
            val left = frame * 2
            val right = minOf(left + 1, frames - 1)
            for (channel in 0 until 4) {
                val a = level[left * 4 + channel].toInt() and 0xFF
                val b = level[right * 4 + channel].toInt() and 0xFF
                assertEquals(maxOf(a, b).toByte(), down[frame * 4 + channel])
            }
        }
        val levels = WaveformAnalysis.mipmaps(level)
        assertTrue(levels.last().size / 4 <= 1024)
        assertTrue(levels.size > 1)
    }

    private fun assertDominant(freq: Double, band: Band) {
        val rate = 44_100
        val split = BandSplit(rate)
        val skip = rate / 5
        var low = 0.0
        var mid = 0.0
        var high = 0.0
        var count = 0
        for (index in 0 until rate) {
            val sample = sin(2.0 * PI * freq * index / rate).toFloat()
            val l = split.low(sample)
            val m = split.mid(sample)
            val h = split.high(sample)
            if (index < skip) continue
            low += l * l
            mid += m * m
            high += h * h
            count++
        }
        val lowRms = sqrt(low / count)
        val midRms = sqrt(mid / count)
        val highRms = sqrt(high / count)
        val dominant = when (band) {
            Band.LOW -> lowRms
            Band.MID -> midRms
            Band.HIGH -> highRms
        }
        val others = when (band) {
            Band.LOW -> maxOf(midRms, highRms)
            Band.MID -> maxOf(lowRms, highRms)
            Band.HIGH -> maxOf(lowRms, midRms)
        }
        assertTrue(
            "$freq Hz $band rms=$dominant others=$others (low=$lowRms mid=$midRms high=$highRms)",
            dominant >= others * 10.0,
        )
    }

    @Test
    fun loudWaveformKeepsBeatContrastAndStaysInsideTheView() {
        val width = 400f
        val hush = WaveformAnalysis.rgbHalfWidth(0.12f, width)
        val quiet = WaveformAnalysis.rgbHalfWidth(0.45f, width)
        val body = WaveformAnalysis.rgbHalfWidth(0.82f, width)
        val kick = WaveformAnalysis.rgbHalfWidth(1f, width)
        assertTrue(kick < width * 0.42f)
        assertTrue(kick > width * 0.38f)
        assertTrue(kick > body)
        assertTrue(body > quiet)
        assertTrue(quiet > hush)
        assertTrue(hush > width * 0.04f)
        assertTrue(kick - body > width * 0.02f)
        assertTrue(WaveformAnalysis.displayLevel(0.2f) > 0.2f)
        assertEquals(0f, WaveformAnalysis.displayLevel(0f), 0.001f)
        assertEquals(1f, WaveformAnalysis.displayLevel(1f), 0.001f)
    }

    @Test
    fun yForAndTimeForAreInverseWithinHalfAPixel() {
        val position = 12_000.0
        val window = 2_000.0
        val height = 640f
        for (pixel in 0 until height.toInt()) {
            val time = WaveformAnalysis.timeFor(pixel.toFloat(), position, window, height)
            val back = WaveformAnalysis.yFor(time, position, window, height)
            assertTrue(kotlin.math.abs(back - pixel) <= 0.5f)
        }
        assertEquals(0f, WaveformAnalysis.yFor(position, position, window, height, anchor = 0f), 0.01f)
        val topTime = WaveformAnalysis.timeFor(0f, position, window, height, anchor = 0f)
        assertEquals(position, topTime, 0.01)
        val topAnchor = app.weddingcue.model.PlayheadPlace.TOP.anchor(640f, 76f)
        assertEquals(76f / 640f, topAnchor, 0.001f)
        assertEquals(0.5f, app.weddingcue.model.PlayheadPlace.CENTER.anchor(640f, 76f), 0.001f)
    }

    private enum class Band { LOW, MID, HIGH }
}
