package it.micheledg.materialious.app.data

import it.micheledg.materialious.feed.Takeout
import it.micheledg.materialious.feed.TakeoutSeed
import java.io.BufferedInputStream
import java.io.InputStream

/** A file the viewer picked: its display name and a way to read it. */
class PickedFile(val name: String, val open: () -> InputStream)

/**
 * Turns what the viewer picked (the whole Takeout zip, or the individual exports) into a seed, streaming every file:
 * a 40 MB history is never held as one string. Null when the files hold no watch history, so a wrong pick never
 * wipes a good earlier import.
 */
object TakeoutImport {
    fun read(files: List<PickedFile>, now: Long): TakeoutSeed? {
        val reader = Takeout.Reader()
        for (f in files) {
            val zip = f.open().buffered().use { isZip(it) }
            if (zip) f.open().use { reader.addZip(it) } else reader.addFile(f.name, f.open)
        }
        return Takeout.seedFromParsed(reader.parsed(), now).takeIf { it.stats.historyEntries > 0 }
    }

    private fun isZip(s: BufferedInputStream): Boolean {
        s.mark(8)
        val h = ByteArray(4)
        val n = s.read(h)
        s.reset()
        return n == 4 && h[0] == 'P'.code.toByte() && h[1] == 'K'.code.toByte() && h[2].toInt() == 3 && h[3].toInt() == 4
    }
}
