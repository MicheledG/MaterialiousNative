package it.micheledg.materialious.sabr.ump

import java.io.ByteArrayOutputStream

/** One complete UMP part: its [type] (see [it.micheledg.materialious.sabr.proto.UmpPartId]) and payload. */
class UmpPart(val type: Int, val data: ByteArray)

/**
 * Incremental parser for YouTube's UMP container: a sequence of `varint type, varint size,
 * payload`. Feed it whatever chunks the network gives; it returns the parts that are complete
 * and keeps the rest for the next chunk.
 *
 * The UMP varint is not protobuf's: the number of leading 1 bits in the first byte gives the
 * length (1 to 5 bytes), the remaining bits and following bytes the value; a first byte of
 * 0xF0 or more is followed by a 32-bit little-endian value.
 */
class UmpReader {
    private var buf = ByteArray(0)
    private var start = 0
    private var end = 0

    /** Bytes held back waiting for the rest of a part. */
    val pendingBytes: Int get() = end - start

    fun feed(chunk: ByteArray, offset: Int = 0, length: Int = chunk.size): List<UmpPart> {
        append(chunk, offset, length)
        val parts = ArrayList<UmpPart>()
        while (true) {
            val type = readVarint(start) ?: break
            val size = readVarint(start + type.length) ?: break
            val headerLen = type.length + size.length
            if (size.value > Int.MAX_VALUE) throw UmpException("Part of ${size.value} bytes")
            val payloadStart = start + headerLen
            if (end - payloadStart < size.value) break
            val payloadEnd = payloadStart + size.value.toInt()
            parts += UmpPart(type.value.toInt(), buf.copyOfRange(payloadStart, payloadEnd))
            start = payloadEnd
        }
        compact()
        return parts
    }

    private fun append(chunk: ByteArray, offset: Int, length: Int) {
        if (length == 0) return
        if (end + length > buf.size) {
            val live = end - start
            val next = ByteArray(maxOf(buf.size * 2, live + length, 4096))
            System.arraycopy(buf, start, next, 0, live)
            buf = next
            start = 0
            end = live
        }
        System.arraycopy(chunk, offset, buf, end, length)
        end += length
    }

    private fun compact() {
        if (start == end) {
            start = 0
            end = 0
        }
    }

    private class Varint(val value: Long, val length: Int)

    private fun readVarint(at: Int): Varint? {
        if (at >= end) return null
        val first = buf[at].toInt() and 0xFF
        val length = when {
            first < 128 -> 1
            first < 192 -> 2
            first < 224 -> 3
            first < 240 -> 4
            else -> 5
        }
        if (at + length > end) return null
        fun b(i: Int) = buf[at + i].toLong() and 0xFF
        val value = when (length) {
            1 -> b(0)
            2 -> (b(0) and 0x3F) or (b(1) shl 6)
            3 -> (b(0) and 0x1F) or (b(1) shl 5) or (b(2) shl 13)
            4 -> (b(0) and 0x0F) or (b(1) shl 4) or (b(2) shl 12) or (b(3) shl 20)
            else -> b(1) or (b(2) shl 8) or (b(3) shl 16) or (b(4) shl 24)
        }
        return Varint(value, length)
    }
}

class UmpException(message: String) : RuntimeException(message)

/** Writes UMP parts: used by tests and to build fixtures. */
object UmpWriter {
    fun varint(out: ByteArrayOutputStream, value: Long) {
        when {
            value < 128 -> out.write(value.toInt())
            value < 1 shl 14 -> {
                out.write(((value and 0x3F) or 0x80).toInt())
                out.write((value shr 6).toInt())
            }
            value < 1 shl 21 -> {
                out.write(((value and 0x1F) or 0xC0).toInt())
                out.write(((value shr 5) and 0xFF).toInt())
                out.write((value shr 13).toInt())
            }
            value < 1 shl 28 -> {
                out.write(((value and 0x0F) or 0xE0).toInt())
                out.write(((value shr 4) and 0xFF).toInt())
                out.write(((value shr 12) and 0xFF).toInt())
                out.write((value shr 20).toInt())
            }
            else -> {
                out.write(0xF0)
                for (i in 0 until 4) out.write(((value shr (8 * i)) and 0xFF).toInt())
            }
        }
    }

    fun part(out: ByteArrayOutputStream, type: Int, payload: ByteArray) {
        varint(out, type.toLong())
        varint(out, payload.size.toLong())
        out.write(payload)
    }
}
