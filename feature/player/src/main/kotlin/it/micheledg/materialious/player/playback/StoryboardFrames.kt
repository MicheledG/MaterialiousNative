package it.micheledg.materialious.player.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import it.micheledg.materialious.network.Storyboard
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The picture the seek preview shows for a position, or null when there is none (yet). */
fun interface FrameSource {
    suspend fun frameAt(positionMs: Long): ImageBitmap?
}

/**
 * Cuts the preview frames of one video out of its storyboard sprite sheets. A sheet is fetched once ([fetchSheet] goes
 * through the backend's proxy, the only way out) and kept for the video, so scrubbing back and forth costs no more requests.
 */
class StoryboardFrames(
    private val level: Storyboard,
    /** The bytes of the sheet at an address; null when it cannot be had. Called off the main thread. */
    private val fetchSheet: suspend (url: String) -> ByteArray?,
    private val keep: Int = KEEP_SHEETS,
) : FrameSource {
    private val lock = Mutex()
    private val sheets = object : LinkedHashMap<Int, Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap?>?) = size > keep
    }
    /** How many sheets were fetched so far (a failed fetch counts once, so a dead address is not asked again and again). */
    var fetched = 0
        private set

    override suspend fun frameAt(positionMs: Long): ImageBitmap? {
        val tile = level.tileAt(positionMs)
        val sheet = lock.withLock {
            if (!sheets.containsKey(tile.sheet)) {
                fetched++
                sheets[tile.sheet] = fetchSheet(level.sheetUrl(tile.sheet))?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
            sheets[tile.sheet]
        } ?: return null
        if (tile.x + tile.width > sheet.width || tile.y + tile.height > sheet.height) return null
        return Bitmap.createBitmap(sheet, tile.x, tile.y, tile.width, tile.height).asImageBitmap()
    }

    private companion object {
        const val KEEP_SHEETS = 10
    }
}
