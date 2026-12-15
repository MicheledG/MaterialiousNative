package it.micheledg.materialious.network.qr

/** A QR code as a square of modules; [dark] is false outside it. The quiet zone is the caller's to draw. */
class QrMatrix internal constructor(val size: Int, private val modules: BooleanArray) {
    fun dark(x: Int, y: Int): Boolean = x in 0 until size && y in 0 until size && modules[y * size + x]
}

/**
 * A small QR Code encoder: byte mode, error correction level M, versions 1 to 40. It is the algorithm of ISO/IEC 18004
 * (as laid out by Nayuki's public domain reference), about 300 lines with no dependency, so a scan of a short address costs
 * the app a few kilobytes instead of a library. Level M survives a glare patch or a dirty panel and still fits a 60
 * character address in version 4 (33 modules).
 */
object QrEncoder {
    // Level M, indexed by version (0 is unused).
    private val eccCodewordsPerBlock = intArrayOf(
        -1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28,
    )
    private val numBlocks = intArrayOf(
        -1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49,
    )
    private const val FORMAT_BITS_M = 0

    /**
     * [text] as UTF-8 bytes. [minVersion] and [mask] exist for the tests (a fixed mask is compared with another encoder's
     * output); the app always lets the encoder choose.
     */
    fun encode(text: String, minVersion: Int = 1, mask: Int? = null): QrMatrix {
        val data = text.toByteArray(Charsets.UTF_8)
        var version = minVersion
        while (true) {
            require(version <= 40) { "The text is too long for a QR code" }
            val capacityBits = dataCodewords(version) * 8
            val countBits = if (version < 10) 8 else 16
            if (4 + countBits + data.size * 8 <= capacityBits && (countBits == 16 || data.size < 256)) break
            version++
        }
        val bits = ArrayList<Boolean>()
        fun append(value: Int, length: Int) { for (i in length - 1 downTo 0) bits.add(((value ushr i) and 1) != 0) }
        append(0b0100, 4)
        append(data.size, if (version < 10) 8 else 16)
        data.forEach { append(it.toInt() and 0xff, 8) }
        val capacityBits = dataCodewords(version) * 8
        append(0, minOf(4, capacityBits - bits.size))
        append(0, (8 - bits.size % 8) % 8)
        var pad = 0xEC
        while (bits.size < capacityBits) { append(pad, 8); pad = pad xor (0xEC xor 0x11) }
        val codewords = ByteArray(bits.size / 8)
        bits.forEachIndexed { i, b -> if (b) codewords[i ushr 3] = (codewords[i ushr 3].toInt() or (1 shl (7 - (i and 7)))).toByte() }
        return Builder(version, addEccAndInterleave(codewords, version)).build(mask)
    }

    private fun rawModules(version: Int): Int {
        var result = (16 * version + 128) * version + 64
        if (version >= 2) {
            val align = version / 7 + 2
            result -= (25 * align - 10) * align - 55
            if (version >= 7) result -= 36
        }
        return result
    }

    private fun dataCodewords(version: Int) = rawModules(version) / 8 - eccCodewordsPerBlock[version] * numBlocks[version]

    private fun addEccAndInterleave(data: ByteArray, version: Int): ByteArray {
        val blocks = numBlocks[version]
        val eccLen = eccCodewordsPerBlock[version]
        val raw = rawModules(version) / 8
        val shortBlocks = blocks - raw % blocks
        val shortLen = raw / blocks
        val divisor = reedSolomonDivisor(eccLen)
        val parts = ArrayList<ByteArray>()
        var k = 0
        for (i in 0 until blocks) {
            val dataLen = shortLen - eccLen + if (i < shortBlocks) 0 else 1
            val dat = data.copyOfRange(k, k + dataLen)
            k += dataLen
            val ecc = reedSolomonRemainder(dat, divisor)
            parts.add(if (i < shortBlocks) dat + ByteArray(1) + ecc else dat + ecc)
        }
        val out = ByteArray(raw)
        var o = 0
        for (i in 0 until parts[0].size) for (j in parts.indices) {
            if (i != shortLen - eccLen || j >= shortBlocks) out[o++] = parts[j][i]
        }
        return out
    }

    private fun reedSolomonDivisor(degree: Int): ByteArray {
        val result = ByteArray(degree)
        result[degree - 1] = 1
        var root = 1
        repeat(degree) {
            for (j in 0 until degree) {
                result[j] = multiply(result[j].toInt() and 0xff, root).toByte()
                if (j + 1 < degree) result[j] = (result[j].toInt() xor result[j + 1].toInt()).toByte()
            }
            root = multiply(root, 0x02)
        }
        return result
    }

    private fun reedSolomonRemainder(data: ByteArray, divisor: ByteArray): ByteArray {
        val result = ByteArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() xor result[0].toInt()) and 0xff
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in result.indices) result[i] = (result[i].toInt() xor multiply(divisor[i].toInt() and 0xff, factor)).toByte()
        }
        return result
    }

    private fun multiply(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    private class Builder(val version: Int, val codewords: ByteArray) {
        val size = version * 4 + 17
        val modules = BooleanArray(size * size)
        val function = BooleanArray(size * size)

        fun build(forced: Int?): QrMatrix {
            drawFunctionPatterns()
            drawCodewords()
            val chosen = forced ?: (0 until 8).minBy { m ->
                applyMask(m); drawFormatBits(m)
                penalty().also { applyMask(m) }
            }
            applyMask(chosen)
            drawFormatBits(chosen)
            return QrMatrix(size, modules)
        }

        fun set(x: Int, y: Int, dark: Boolean) { modules[y * size + x] = dark; function[y * size + x] = true }
        fun bit(v: Int, i: Int) = ((v ushr i) and 1) != 0

        fun drawFunctionPatterns() {
            for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
            finder(3, 3); finder(size - 4, 3); finder(3, size - 4)
            val pos = alignmentPositions()
            for (i in pos.indices) for (j in pos.indices) {
                if ((i == 0 && j == 0) || (i == 0 && j == pos.size - 1) || (i == pos.size - 1 && j == 0)) continue
                alignment(pos[i], pos[j])
            }
            drawFormatBits(0)
            drawVersion()
        }

        fun finder(x: Int, y: Int) {
            for (dy in -4..4) for (dx in -4..4) {
                val dist = maxOf(Math.abs(dx), Math.abs(dy))
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until size && yy in 0 until size) set(xx, yy, dist != 2 && dist != 4)
            }
        }

        fun alignment(x: Int, y: Int) {
            for (dy in -2..2) for (dx in -2..2) set(x + dx, y + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
        }

        fun alignmentPositions(): IntArray {
            if (version == 1) return IntArray(0)
            val n = version / 7 + 2
            val step = if (version == 32) 26 else (version * 4 + n * 2 + 1) / (n * 2 - 2) * 2
            val result = IntArray(n)
            result[0] = 6
            var p = size - 7
            for (i in n - 1 downTo 1) { result[i] = p; p -= step }
            return result
        }

        fun drawFormatBits(mask: Int) {
            val data = (FORMAT_BITS_M shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = ((data shl 10) or rem) xor 0x5412
            for (i in 0..5) set(8, i, bit(bits, i))
            set(8, 7, bit(bits, 6)); set(8, 8, bit(bits, 7)); set(7, 8, bit(bits, 8))
            for (i in 9..14) set(14 - i, 8, bit(bits, i))
            for (i in 0..7) set(size - 1 - i, 8, bit(bits, i))
            for (i in 8..14) set(8, size - 15 + i, bit(bits, i))
            set(8, size - 8, true)
        }

        fun drawVersion() {
            if (version < 7) return
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val a = size - 11 + i % 3
                val b = i / 3
                set(a, b, bit(bits, i)); set(b, a, bit(bits, i))
            }
        }

        fun drawCodewords() {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until size) for (j in 0..1) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!function[y * size + x] && i < codewords.size * 8) {
                        modules[y * size + x] = bit(codewords[i ushr 3].toInt(), 7 - (i and 7))
                        i++
                    }
                }
                right -= 2
            }
        }

        fun applyMask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (invert && !function[y * size + x]) modules[y * size + x] = !modules[y * size + x]
            }
        }

        fun penalty(): Int {
            var result = 0
            for (y in 0 until size) {
                var color = false; var run = 0; val history = IntArray(7)
                for (x in 0 until size) {
                    if (modules[y * size + x] == color) {
                        run++
                        if (run == 5) result += 3 else if (run > 5) result++
                    } else {
                        addHistory(run, history)
                        if (!color) result += countPatterns(history) * 40
                        color = modules[y * size + x]; run = 1
                    }
                }
                result += terminateAndCount(color, run, history) * 40
            }
            for (x in 0 until size) {
                var color = false; var run = 0; val history = IntArray(7)
                for (y in 0 until size) {
                    if (modules[y * size + x] == color) {
                        run++
                        if (run == 5) result += 3 else if (run > 5) result++
                    } else {
                        addHistory(run, history)
                        if (!color) result += countPatterns(history) * 40
                        color = modules[y * size + x]; run = 1
                    }
                }
                result += terminateAndCount(color, run, history) * 40
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] && c == modules[(y + 1) * size + x] && c == modules[(y + 1) * size + x + 1]) result += 3
            }
            val dark = modules.count { it }
            val total = size * size
            val k = (Math.abs(dark * 20 - total * 10) + total - 1) / total - 1
            return result + k * 10
        }

        fun countPatterns(h: IntArray): Int {
            val n = h[1]
            val core = n > 0 && h[2] == n && h[3] == n * 3 && h[4] == n && h[5] == n
            return (if (core && h[0] >= n * 4 && h[6] >= n) 1 else 0) + (if (core && h[6] >= n * 4 && h[0] >= n) 1 else 0)
        }

        fun terminateAndCount(runColor: Boolean, runLength: Int, h: IntArray): Int {
            var length = runLength
            if (runColor) { addHistory(length, h); length = 0 }
            length += size
            addHistory(length, h)
            return countPatterns(h)
        }

        fun addHistory(runLength: Int, h: IntArray) {
            val length = if (h[0] == 0) runLength + size else runLength
            System.arraycopy(h, 0, h, 1, h.size - 1)
            h[0] = length
        }
    }
}
