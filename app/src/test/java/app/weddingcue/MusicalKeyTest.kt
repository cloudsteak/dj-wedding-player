package app.weddingcue

import app.weddingcue.engine.MusicalKey
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicalKeyTest {
    @Test
    fun cMajorTriadIsC() {
        val chroma = FloatArray(12)
        chroma[0] = 4f
        chroma[4] = 2f
        chroma[7] = 3f
        assertEquals("C", MusicalKey.fromChroma(chroma))
    }

    @Test
    fun aMinorTriadIsAm() {
        val chroma = FloatArray(12)
        chroma[9] = 4f
        chroma[0] = 2f
        chroma[4] = 3f
        assertEquals("Am", MusicalKey.fromChroma(chroma))
    }

    @Test
    fun silenceHasNoKey() {
        assertEquals("", MusicalKey.fromChroma(FloatArray(12)))
    }
}
