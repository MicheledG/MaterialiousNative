package it.micheledg.materialious.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoryboardTest {
    private val answer = """
        {"storyboards":[
          {"url":"/api/v1/storyboards/abc?width=48&height=27","templateUrl":"https://i.ytimg.com/sb/abc/storyboard3_L0/M${'$'}M.jpg?sigh=a","width":48,"height":27,"count":100,"interval":0,"storyboardWidth":10,"storyboardHeight":10,"storyboardCount":1},
          {"url":"/api/v1/storyboards/abc?width=80&height=45","templateUrl":"https://i.ytimg.com/sb/abc/storyboard3_L1/M${'$'}M.jpg?sigh=b","width":80,"height":45,"count":100,"interval":10000,"storyboardWidth":10,"storyboardHeight":10,"storyboardCount":1},
          {"url":"/api/v1/storyboards/abc?width=160&height=90","templateUrl":"https://i.ytimg.com/sb/abc/storyboard3_L2/M${'$'}M.jpg?sigh=c","width":160,"height":90,"count":225,"interval":4000,"storyboardWidth":5,"storyboardHeight":5,"storyboardCount":9},
          {"url":"/api/v1/storyboards/abc?width=320&height=180","templateUrl":"https://i.ytimg.com/sb/abc/storyboard3_L3/M${'$'}M.jpg?sigh=d","width":320,"height":180,"count":225,"interval":4000,"storyboardWidth":3,"storyboardHeight":3,"storyboardCount":25}
        ]}
    """.trimIndent()

    private val levels = Storyboard.parse(Json.parseToJsonElement(answer))

    @Test
    fun `it reads every level of the answer`() {
        assertEquals(4, levels.size)
        assertEquals(160, levels[2].width)
        assertEquals(5, levels[2].columns)
        assertEquals(4000L, levels[2].intervalMs)
    }

    @Test
    fun `the best level is the smallest one that is sharp enough, and a level without an interval is never used`() {
        assertEquals(160, Storyboard.best(levels)?.width)
        assertEquals(80, Storyboard.best(levels.take(2))?.width)
        assertNull(Storyboard.best(levels.take(1)))
    }

    @Test
    fun `the tile of a position is cut from the right sheet at the right place`() {
        val level = levels[2]
        // Frame 0 is the top-left tile of sheet 0.
        assertEquals(StoryboardTile(0, 0, 0, 160, 90), level.tileAt(0))
        // 3 s is still frame 0; 4 s is frame 1.
        assertEquals(StoryboardTile(0, 0, 0, 160, 90), level.tileAt(3_999))
        assertEquals(StoryboardTile(0, 160, 0, 160, 90), level.tileAt(4_000))
        // Frame 7: second row (5 per row), third column.
        assertEquals(StoryboardTile(0, 2 * 160, 90, 160, 90), level.tileAt(7 * 4_000L + 10))
        // 25 tiles per sheet: frame 25 opens sheet 1, frame 52 is sheet 2, tile 2 (row 0, column 2).
        assertEquals(StoryboardTile(1, 0, 0, 160, 90), level.tileAt(25 * 4_000L))
        assertEquals(StoryboardTile(2, 2 * 160, 0, 160, 90), level.tileAt(52 * 4_000L))
    }

    @Test
    fun `a position past the end uses the last frame, and a negative one the first`() {
        val level = levels[2]
        // 225 frames: the last is number 224, in sheet 8 at tile 24 (row 4, column 4).
        assertEquals(StoryboardTile(8, 4 * 160, 4 * 90, 160, 90), level.tileAt(10_000_000))
        assertEquals(StoryboardTile(0, 0, 0, 160, 90), level.tileAt(-50))
    }

    @Test
    fun `the sheet address replaces the placeholder`() {
        assertEquals("https://i.ytimg.com/sb/abc/storyboard3_L2/M3.jpg?sigh=c", levels[2].sheetUrl(3))
    }

    @Test
    fun `an answer without storyboards gives none`() {
        assertEquals(emptyList<Storyboard>(), Storyboard.parse(Json.parseToJsonElement("""{"storyboards":[]}""")))
        assertEquals(emptyList<Storyboard>(), Storyboard.parse(Json.parseToJsonElement("""[]""")))
    }
}
