package it.micheledg.materialious.player.playback

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import it.micheledg.materialious.network.Storyboard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StoryboardFramesTest {
    // 5 x 5 tiles of 160 x 90; the tile at column c, row r is painted with a colour that says which it is.
    private fun tileColor(index: Int) = Color.rgb(index * 9, 255 - index * 9, 100)

    private fun sheetPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(800, 450, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (i in 0 until 25) {
            val x = (i % 5) * 160f
            val y = (i / 5) * 90f
            canvas.drawRect(x, y, x + 160f, y + 90f, Paint().apply { color = tileColor(i) })
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private val level = Storyboard("https://i.ytimg.com/sb/abc/storyboard3_L2/M\$M.jpg?sigh=c", 160, 90, count = 225, intervalMs = 4_000, columns = 5, rows = 5)

    @Test
    fun `the frame of a position is its tile of the sheet`() = runBlocking {
        val asked = ArrayList<String>()
        val frames = StoryboardFrames(level, { asked += it; sheetPng() })
        val frame = frames.frameAt(7 * 4_000L)!!.asAndroidBitmap()
        assertEquals(160, frame.width)
        assertEquals(90, frame.height)
        assertEquals(tileColor(7), frame.getPixel(80, 45))
        assertEquals(listOf("https://i.ytimg.com/sb/abc/storyboard3_L2/M0.jpg?sigh=c"), asked)
    }

    @Test
    fun `a sheet is fetched once however many frames are cut from it`() = runBlocking {
        val frames = StoryboardFrames(level, { sheetPng() })
        frames.frameAt(0)
        frames.frameAt(4_000)
        frames.frameAt(96_000)
        assertEquals(1, frames.fetched)
        // Frame 25 opens the next sheet.
        frames.frameAt(25 * 4_000L)
        assertEquals(2, frames.fetched)
    }

    @Test
    fun `a sheet that cannot be had gives no frame and is not asked for again`() = runBlocking {
        val frames = StoryboardFrames(level, { null })
        assertNull(frames.frameAt(0))
        assertNull(frames.frameAt(1_000))
        assertEquals(1, frames.fetched)
    }

    @Test
    fun `the oldest sheet is dropped when more than the cache holds are used`() = runBlocking {
        val frames = StoryboardFrames(level, { sheetPng() }, keep = 2)
        for (sheet in 0..2) frames.frameAt(sheet * 25 * 4_000L)
        assertEquals(3, frames.fetched)
        // Sheet 2 and 1 are kept; sheet 0 is fetched again.
        assertNotNull(frames.frameAt(2 * 25 * 4_000L))
        assertEquals(3, frames.fetched)
        frames.frameAt(0)
        assertEquals(4, frames.fetched)
    }
}
