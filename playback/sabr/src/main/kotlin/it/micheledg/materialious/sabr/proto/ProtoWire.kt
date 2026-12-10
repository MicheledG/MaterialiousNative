package it.micheledg.materialious.sabr.proto

import java.io.ByteArrayOutputStream

/**
 * Minimal protobuf wire-format writer: only what the SABR request needs.
 *
 * Field numbers are those of the `video_streaming` messages in LuanRT's
 * `googlevideo` (MIT), read from its generated encoders.
 */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun rawVarint(value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun tag(field: Int, wireType: Int) = rawVarint(((field shl 3) or wireType).toLong())

    /** int32, int64, uint64, bool and enums: a negative value takes ten bytes, as protobuf does. */
    fun int(field: Int, value: Long) {
        tag(field, 0)
        rawVarint(value)
    }

    fun int(field: Int, value: Int) = int(field, value.toLong())

    fun bool(field: Int, value: Boolean) = int(field, if (value) 1L else 0L)

    fun bytes(field: Int, value: ByteArray) {
        tag(field, 2)
        rawVarint(value.size.toLong())
        out.write(value)
    }

    fun string(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun message(field: Int, body: ProtoWriter.() -> Unit) {
        bytes(field, ProtoWriter().apply(body).toByteArray())
    }
}

/** A field read off the wire. [value] holds a varint or fixed value; [bytes] a length-delimited one. */
class ProtoField(val number: Int, val wireType: Int, val value: Long, val bytes: ByteArray?) {
    fun asInt(): Int = value.toInt()
    fun asLong(): Long = value
    fun asBool(): Boolean = value != 0L
    fun asString(): String = String(bytes ?: ByteArray(0), Charsets.UTF_8)
    fun asBytes(): ByteArray = bytes ?: ByteArray(0)
}

class ProtoException(message: String) : RuntimeException(message)

/**
 * Reads every field of one message. Unknown fields are returned like known ones, so a
 * decoder simply ignores the numbers it does not know.
 */
fun readFields(data: ByteArray): List<ProtoField> {
    val fields = ArrayList<ProtoField>()
    var pos = 0

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= data.size) throw ProtoException("Truncated varint")
            val b = data[pos++].toInt()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            if (shift > 63) throw ProtoException("Varint too long")
        }
    }

    while (pos < data.size) {
        val key = varint()
        val number = (key ushr 3).toInt()
        when (val wireType = (key and 7).toInt()) {
            0 -> fields += ProtoField(number, wireType, varint(), null)
            1 -> {
                if (pos + 8 > data.size) throw ProtoException("Truncated fixed64")
                var v = 0L
                for (i in 0 until 8) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
                pos += 8
                fields += ProtoField(number, wireType, v, null)
            }
            2 -> {
                val len = varint().toInt()
                if (len < 0 || pos + len > data.size) throw ProtoException("Truncated length-delimited field")
                fields += ProtoField(number, wireType, 0, data.copyOfRange(pos, pos + len))
                pos += len
            }
            5 -> {
                if (pos + 4 > data.size) throw ProtoException("Truncated fixed32")
                var v = 0L
                for (i in 0 until 4) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
                pos += 4
                fields += ProtoField(number, wireType, v, null)
            }
            else -> throw ProtoException("Unsupported wire type $wireType")
        }
    }
    return fields
}
