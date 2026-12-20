package app.weddingcue

import app.weddingcue.model.KeyNotation
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyNotationTest {
    @Test
    fun classicKeepsTheLetter() {
        assertEquals("Am", KeyNotation.CLASSIC.format("Am"))
        assertEquals("F#", KeyNotation.CLASSIC.format("F#"))
    }

    @Test
    fun camelotUsesTheWheel() {
        assertEquals("8B", KeyNotation.CAMELOT.format("C"))
        assertEquals("8A", KeyNotation.CAMELOT.format("Am"))
        assertEquals("2B", KeyNotation.CAMELOT.format("F#"))
        assertEquals("11A", KeyNotation.CAMELOT.format("F#m"))
    }
}
