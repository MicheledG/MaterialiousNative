package it.micheledg.materialious.sabr

import it.micheledg.materialious.sabr.ump.UmpReader
import it.micheledg.materialious.sabr.ump.UmpWriter
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class UmpReaderTest {
    private fun stream(vararg parts: Pair<Int, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((type, payload) in parts) UmpWriter.part(out, type, payload)
        return out.toByteArray()
    }

    private fun payload(size: Int, seed: Int) = ByteArray(size) { (it * 31 + seed).toByte() }

    @Test
    fun `a stream of parts reads back whole`() {
        val parts = listOf(20 to payload(30, 1), 21 to payload(5000, 2), 22 to payload(1, 3), 58 to payload(2, 4))
        val read = UmpReader().feed(stream(*parts.toTypedArray()))
        assertEquals(parts.map { it.first }, read.map { it.type })
        parts.zip(read).forEach { (expected, got) -> assertArrayEquals(expected.second, got.data) }
    }

    @Test
    fun `every part size class survives, one to five byte lengths`() {
        // Sizes straddle 2^7, 2^14, 2^21 and the 28-bit limit of the four-byte form.
        val sizes = listOf(0, 1, 127, 128, 16383, 16384, 70_000)
        val parts = sizes.mapIndexed { i, n -> (20 + i) to payload(n, i) }
        val read = UmpReader().feed(stream(*parts.toTypedArray()))
        assertEquals(sizes, read.map { it.data.size })
    }

    @Test
    fun `part types above 127 use the longer forms`() {
        val out = ByteArrayOutputStream()
        for (type in listOf(0, 127, 128, 16383, 16384, 2_097_152, 268_435_456)) UmpWriter.part(out, type, byteArrayOf(7))
        val read = UmpReader().feed(out.toByteArray())
        assertEquals(listOf(0, 127, 128, 16383, 16384, 2_097_152, 268_435_456), read.map { it.type })
    }

    @Test
    fun `chunks of any size give the same parts as one read`() {
        val parts = listOf(20 to payload(40, 1), 21 to payload(9000, 2), 22 to payload(1, 3), 43 to payload(300, 4))
        val bytes = stream(*parts.toTypedArray())
        for (chunk in listOf(1, 2, 3, 7, 100, 4096, bytes.size)) {
            val reader = UmpReader()
            val got = ArrayList<Pair<Int, ByteArray>>()
            var pos = 0
            while (pos < bytes.size) {
                val n = minOf(chunk, bytes.size - pos)
                reader.feed(bytes, pos, n).forEach { got += it.type to it.data }
                pos += n
            }
            assertEquals("chunk size $chunk", parts.map { it.first }, got.map { it.first })
            parts.zip(got).forEach { (e, g) -> assertArrayEquals("chunk size $chunk", e.second, g.second) }
            assertEquals(0, reader.pendingBytes)
        }
    }

    @Test
    fun `half a part stays pending`() {
        val bytes = stream(21 to payload(100, 1))
        val reader = UmpReader()
        assertEquals(0, reader.feed(bytes, 0, 50).size)
        assertEquals(50, reader.pendingBytes)
        assertEquals(1, reader.feed(bytes, 50, bytes.size - 50).size)
    }
}
