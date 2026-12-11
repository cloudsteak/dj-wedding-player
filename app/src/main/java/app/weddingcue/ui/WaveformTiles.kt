package app.weddingcue.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.weddingcue.engine.WaveformAnalysis
import app.weddingcue.model.Waveform
import app.weddingcue.model.WaveformStyle

/** At most eight zoom tiles per deck, plus one overview bitmap. */
internal class WaveformTileCache(private val capacity: Int = 8) {
    private val order = ArrayDeque<String>()
    private val tiles = HashMap<String, ImageBitmap>()
    var overview: ImageBitmap? = null
    var overviewKey: String? = null

    fun tile(key: String): ImageBitmap? {
        val found = tiles[key] ?: return null
        order.remove(key)
        order.addLast(key)
        return found
    }

    fun putTile(key: String, bitmap: ImageBitmap) {
        if (tiles.put(key, bitmap) == null) order.addLast(key)
        while (order.size > capacity) tiles.remove(order.removeFirst())
    }

    fun clearTiles() {
        tiles.clear()
        order.clear()
    }

    fun clear() {
        clearTiles()
        overview = null
        overviewKey = null
    }
}

internal fun renderWaveBitmap(
    waveform: Waveform,
    style: WaveformStyle,
    fromMs: Double,
    toMs: Double,
    width: Int,
    height: Int,
    vertical: Boolean,
): ImageBitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val data = waveform.data
    val span = kotlin.math.abs(toMs - fromMs).coerceAtLeast(1.0)
    val along = if (vertical) height else width
    val level = WaveformAnalysis.mipmapLevel(span, data.bucketMs, along.toFloat(), data.levels.size)
    val paint = Paint()
    val pixels = along.coerceAtLeast(1)
    for (pixel in 0 until pixels) {
        val start = fromMs + span * pixel / pixels
        val end = fromMs + span * (pixel + 1) / pixels
        val sample = WaveformAnalysis.maxBetween(data, level, start, end)
        if (vertical) {
            if (style == WaveformStyle.RGB) {
                paint.color = rgb(sample.low, sample.mid, sample.high)
                val half = WaveformAnalysis.rgbHalfWidth(sample.peak, width.toFloat())
                canvas.drawRect(width / 2f - half, pixel.toFloat(), width / 2f + half, pixel + 1f, paint)
            } else {
                band(canvas, paint, sample.low, 0xFF2070FF.toInt(), 0.47f, pixel, width)
                band(canvas, paint, sample.mid, 0xFFFF961E.toInt(), 0.40f, pixel, width)
                band(canvas, paint, sample.high, 0xFFF5F5F5.toInt(), 0.30f, pixel, width)
            }
        } else if (style == WaveformStyle.RGB) {
            paint.color = rgb(sample.low, sample.mid, sample.high)
            val half = WaveformAnalysis.rgbHalfWidth(sample.peak, height.toFloat())
            canvas.drawRect(pixel.toFloat(), height / 2f - half, pixel + 1f, height / 2f + half, paint)
        } else {
            column(canvas, paint, sample.low, 0xFF2070FF.toInt(), 0.47f, pixel, height)
            column(canvas, paint, sample.mid, 0xFFFF961E.toInt(), 0.40f, pixel, height)
            column(canvas, paint, sample.high, 0xFFF5F5F5.toInt(), 0.30f, pixel, height)
        }
    }
    return bitmap.asImageBitmap()
}

private fun rgb(low: Float, mid: Float, high: Float): Int {
    val color = WaveformAnalysis.rgbColor(low, mid, high)
    return android.graphics.Color.rgb(
        (color.red * 255f).toInt().coerceIn(0, 255),
        (color.green * 255f).toInt().coerceIn(0, 255),
        (color.blue * 255f).toInt().coerceIn(0, 255),
    )
}

private fun band(canvas: Canvas, paint: Paint, value: Float, color: Int, fraction: Float, y: Int, width: Int) {
    paint.color = color
    val half = WaveformAnalysis.bandHalfWidth(value, width.toFloat(), fraction)
    canvas.drawRect(width / 2f - half, y.toFloat(), width / 2f + half, y + 1f, paint)
}

private fun column(canvas: Canvas, paint: Paint, value: Float, color: Int, fraction: Float, x: Int, height: Int) {
    paint.color = color
    val half = WaveformAnalysis.bandHalfWidth(value, height.toFloat(), fraction)
    canvas.drawRect(x.toFloat(), height / 2f - half, x + 1f, height / 2f + half, paint)
}
