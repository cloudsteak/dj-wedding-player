package app.weddingcue.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class EditableGrid(
    val bpm: Double,
    val firstBeatMs: Long,
    val downbeatBeatIndex: Int,
)

object GridEdit {
    private const val BPM_MIN = 40.0
    private const val BPM_MAX = 400.0

    fun timesTwo(grid: EditableGrid): EditableGrid {
        return grid.copy(
            bpm = (grid.bpm * 2.0).coerceIn(BPM_MIN, BPM_MAX),
            downbeatBeatIndex = floorMod(grid.downbeatBeatIndex * 2, 4),
        )
    }

    fun half(grid: EditableGrid): EditableGrid {
        return grid.copy(
            bpm = (grid.bpm / 2.0).coerceIn(BPM_MIN, BPM_MAX),
            downbeatBeatIndex = floorMod(grid.downbeatBeatIndex / 2, 4),
        )
    }

    fun shift(grid: EditableGrid, deltaMs: Long): EditableGrid {
        val period = 60_000.0 / grid.bpm
        var first = grid.firstBeatMs + deltaMs
        if (period > 0.0) {
            first -= (floor(first / period) * period).roundToLong()
            if (first < 0L) first += period.roundToLong()
        }
        return grid.copy(firstBeatMs = first.coerceAtLeast(0L))
    }

    /** The beat nearest the playhead becomes the downbeat. */
    fun downbeatHere(grid: EditableGrid, positionMs: Long): EditableGrid {
        val period = 60_000.0 / grid.bpm
        if (period <= 0.0) return grid
        val beat = round((positionMs - grid.firstBeatMs) / period).toLong()
        return grid.copy(downbeatBeatIndex = floorMod(beat.toInt(), 4))
    }

    fun setBpm(grid: EditableGrid, bpm: Double): EditableGrid {
        val snapped = round(bpm * 100.0) / 100.0
        return grid.copy(bpm = snapped.coerceIn(BPM_MIN, BPM_MAX))
    }

    fun beatTimes(grid: EditableGrid, count: Int): List<Long> {
        val period = 60_000.0 / grid.bpm
        return List(count) { index -> round(grid.firstBeatMs + index * period).toLong() }
    }

    private fun floorMod(value: Int, modulo: Int): Int {
        val mod = value % modulo
        return if (mod < 0) mod + modulo else mod
    }
}

data class StoredGrid(
    val bpm: Float?,
    val firstBeatMs: Long?,
    val downbeatBeatIndex: Int,
    val downbeatConfident: Boolean,
    val tempoStable: Boolean,
)

/**
 * A locked grid is the user's. Reanalysis keeps it. A failed measurement
 * (null) does not invent a grid, except while the lock is on.
 */
fun mergeAnalysis(locked: Boolean, stored: StoredGrid, measured: StoredGrid?): StoredGrid? =
    if (locked) stored else measured

/** Drifting tempo may be aligned once. It must not stay in sync lock. */
object SyncPolicy {
    fun holdLock(tempoStable: Boolean): Boolean = tempoStable
}

object GridQuality {
    fun downbeat(
        bass: FloatArray,
        low: FloatArray,
        mid: FloatArray,
        high: FloatArray,
        hopMs: Float,
        bpm: Float,
        firstBeatMs: Long,
    ): Pair<Int, Boolean> {
        if (bpm <= 0f || hopMs <= 0f || bass.isEmpty()) return 0 to false
        val periodMs = 60_000.0 / bpm
        val scores = DoubleArray(4)
        val counts = IntArray(4)
        var beat = 0
        while (true) {
            val time = firstBeatMs + beat * periodMs
            val center = (time / hopMs).toInt()
            if (center >= bass.size) break
            if (center >= 0) {
                val phase = floorMod(beat, 4)
                scores[phase] += bassAround(bass, hopMs, center) + 0.5 * specChange(low, mid, high, hopMs, center)
                counts[phase]++
            }
            beat++
            if (beat > 100_000) break
        }
        var best = 0
        var second = 0.0
        var max = -1.0
        for (phase in 0..3) {
            val mean = if (counts[phase] == 0) 0.0 else scores[phase] / counts[phase]
            if (mean > max) {
                second = max
                max = mean
                best = phase
            } else if (mean > second) {
                second = mean
            }
        }
        if (max < 0.0) return 0 to false
        val confident = second <= 0.0 || max / second >= 1.1
        return best to confident
    }

    fun tempoStable(
        onset: FloatArray,
        hopMs: Float,
        bpm: Float,
        firstBeatMs: Long,
    ): Boolean {
        if (bpm <= 0f || hopMs <= 0f || onset.size < 8) return true
        val periodHops = 60_000.0 / bpm / hopMs
        val origin = firstBeatMs / hopMs.toDouble()
        val residuals = ArrayList<Double>()
        var beat = 0
        while (true) {
            val center = origin + beat * periodHops
            if (center >= onset.size - 2) break
            val window = maxOf(2, (periodHops * 0.2).toInt())
            val peak = peakNear(onset, center, window)
            if (peak == null) {
                beat++
                continue
            }
            residuals += abs(peak - center) * hopMs
            beat++
            if (beat > 100_000) break
        }
        val window = 32
        if (residuals.size < window) return true
        var bad = 0
        var total = 0
        var start = 0
        while (start + window <= residuals.size) {
            val slice = residuals.subList(start, start + window).sorted()
            val median = (slice[window / 2 - 1] + slice[window / 2]) / 2.0
            if (median > 15.0) bad++
            total++
            start += 8
        }
        return total == 0 || bad.toDouble() / total <= 0.10
    }

    private fun bassAround(bass: FloatArray, hopMs: Float, center: Int): Double {
        val radius = maxOf(1, (30f / hopMs).roundToInt())
        val from = (center - radius).coerceAtLeast(0)
        val to = (center + radius).coerceAtMost(bass.lastIndex)
        var sum = 0.0
        for (index in from..to) sum += bass[index]
        return sum / (to - from + 1)
    }

    private fun specChange(
        low: FloatArray,
        mid: FloatArray,
        high: FloatArray,
        hopMs: Float,
        center: Int,
    ): Double {
        val radius = maxOf(1, (100f / hopMs).roundToInt())
        return bandDelta(low, center, radius) + bandDelta(mid, center, radius) + bandDelta(high, center, radius)
    }

    private fun bandDelta(band: FloatArray, center: Int, radius: Int): Double {
        if (band.isEmpty()) return 0.0
        val before = mean(band, center - radius, center)
        val after = mean(band, center, center + radius)
        return abs(after - before)
    }

    private fun mean(values: FloatArray, from: Int, to: Int): Double {
        val start = from.coerceIn(0, values.lastIndex)
        val end = to.coerceIn(0, values.lastIndex)
        if (end < start) return 0.0
        var sum = 0.0
        for (index in start..end) sum += values[index]
        return sum / (end - start + 1)
    }

    private fun peakNear(onset: FloatArray, center: Double, window: Int): Double? {
        val lo = center.toInt() - window
        val hi = center.toInt() + window
        if (lo < 1 || hi >= onset.size - 1) return null
        var peak = lo
        for (index in lo..hi) if (onset[index] > onset[peak]) peak = index
        val left = onset[peak - 1]
        val mid = onset[peak]
        val right = onset[peak + 1]
        val denom = left - 2f * mid + right
        val shift = if (denom != 0f) (0.5f * (left - right) / denom).coerceIn(-0.5f, 0.5f) else 0f
        return peak + shift.toDouble()
    }

    private fun floorMod(value: Int, modulo: Int): Int {
        val mod = value % modulo
        return if (mod < 0) mod + modulo else mod
    }
}
