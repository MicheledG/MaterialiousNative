package it.micheledg.materialious.network

import it.micheledg.materialious.network.qr.QrEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `golden.txt` holds, per line, a text in hex and the modules of the code libqrencode 4 makes for it (byte mode, level M),
 * one row per comma-separated field. The encoder has to reproduce them bit for bit, mask choice included.
 */
class QrEncoderTest {
    private val golden: List<Pair<String, List<String>>> = QrEncoderTest::class.java.getResourceAsStream("/qr/golden.txt")!!
        .bufferedReader().readLines().filter { it.isNotBlank() }.map { line ->
            val (hex, rows) = line.split(' ')
            String(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), Charsets.UTF_8) to rows.split(',')
        }

    /** The mask the reference picked, read back from its first copy of the format information. */
    private fun maskOf(rows: List<String>): Int {
        fun at(x: Int, y: Int) = if (rows[y][x] == '1') 1 else 0
        var bits = 0
        for (i in 0..5) bits = bits or (at(8, i) shl i)
        bits = bits or (at(8, 7) shl 6) or (at(8, 8) shl 7) or (at(7, 8) shl 8)
        for (i in 9..14) bits = bits or (at(14 - i, 8) shl i)
        return ((bits xor 0x5412) shr 10) and 7
    }

    @Test
    fun `every golden text encodes to the reference modules with the reference mask`() {
        assertTrue(golden.size >= 8)
        for ((text, rows) in golden) {
            val m = QrEncoder.encode(text, mask = maskOf(rows))
            assertEquals("size of ${text.take(20)}", rows.size, m.size)
            for (y in rows.indices) {
                val got = (0 until m.size).joinToString("") { x -> if (m.dark(x, y)) "1" else "0" }
                assertEquals("row $y of ${text.take(20)}", rows[y], got)
            }
        }
    }

    @Test
    fun `the mask it chooses on its own is the reference's for the addresses the app makes`() {
        for ((text, rows) in golden.filter { it.first.startsWith("https://") }) {
            val m = QrEncoder.encode(text)
            for (y in rows.indices) {
                assertEquals("row $y of $text", rows[y], (0 until m.size).joinToString("") { x -> if (m.dark(x, y)) "1" else "0" })
            }
        }
    }

    @Test
    fun `a link of the app is version 4`() {
        assertEquals(33, QrEncoder.encode("https://yt.miro.micheledg.it/link?c=K7M2Q9XA&k=q").size)
        assertEquals(21, QrEncoder.encode("A").size)
    }

    @Test
    fun `outside the matrix nothing is dark`() {
        val m = QrEncoder.encode("A")
        assertEquals(false, m.dark(-1, 0))
        assertEquals(false, m.dark(0, m.size))
        // The top left finder pattern's corner is dark.
        assertEquals(true, m.dark(0, 0))
    }
}
