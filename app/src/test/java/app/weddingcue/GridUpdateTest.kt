package app.weddingcue

import app.weddingcue.data.GridUpdateChoice
import app.weddingcue.data.gridUpdateChoice
import app.weddingcue.engine.BeatGrid
import org.junit.Assert.assertEquals
import org.junit.Test

class GridUpdateTest {
    @Test
    fun currentDetectorDoesNotAsk() {
        assertEquals(GridUpdateChoice.UpToDate, gridUpdateChoice(BeatGrid.VERSION, BeatGrid.VERSION, 400))
        assertEquals(GridUpdateChoice.UpToDate, gridUpdateChoice(BeatGrid.VERSION + 1, BeatGrid.VERSION, 12))
    }

    @Test
    fun emptyLibraryJustRecordsTheVersion() {
        assertEquals(GridUpdateChoice.Stamp, gridUpdateChoice(0, BeatGrid.VERSION, 0))
        assertEquals(GridUpdateChoice.Stamp, gridUpdateChoice(BeatGrid.VERSION - 1, BeatGrid.VERSION, 0))
    }

    @Test
    fun measuredLibraryAsksInsteadOfStarting() {
        assertEquals(GridUpdateChoice.Ask, gridUpdateChoice(0, BeatGrid.VERSION, 1))
        assertEquals(GridUpdateChoice.Ask, gridUpdateChoice(BeatGrid.VERSION - 1, BeatGrid.VERSION, 400))
    }
}
