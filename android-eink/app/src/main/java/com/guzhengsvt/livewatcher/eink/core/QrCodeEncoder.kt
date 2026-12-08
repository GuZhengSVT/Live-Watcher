package com.guzhengsvt.livewatcher.eink.core

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level M, Versions 1..10)
 * tailored for rendering razor-sharp un-antialiased monochrome QR codes on e-ink displays.
 */
internal object QrCodeEncoder {
    data class Matrix(val size: Int, val modules: BooleanArray) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]
    }

    // ECC Level M parameters for Versions 1..10:
    // totalCodewords, ecCodewordsPerBlock, group1Blocks, group1Data, group2Blocks, group2Data
    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int,
        val alignmentPositions: IntArray,
    ) {
        val totalDataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
        val maxByteCapacity: Int
            get() {
                val charCountBits = if (version <= 9) 8 else 16
                return (totalDataCodewords * 8 - 4 - charCountBits) / 8
            }
    }

    private val VERSIONS = listOf(
        VersionSpec(1, 26, 10, 1, 16, 0, 0, intArrayOf()),
        VersionSpec(2, 44, 16, 1, 28, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 70, 26, 1, 44, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 100, 18, 2, 32, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 134, 24, 2, 43, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 172, 16, 4, 27, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 196, 18, 4, 31, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 22, 2, 38, 2, 39, intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 22, 3, 36, 2, 37, intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 26, 4, 43, 1, 44, intArrayOf(6, 28, 50)),
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun rsGenerator(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsRemainder(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGenerator(ecLen)
        val buf = IntArray(data.size + ecLen)
        System.arraycopy(data, 0, buf, 0, data.size)
        for (i in data.indices) {
            val factor = buf[i]
            if (factor != 0) {
                for (j in gen.indices) {
                    buf[i + j] = buf[i + j] xor gfMul(gen[j], factor)
                }
            }
        }
        return buf.copyOfRange(data.size, buf.size)
    }

    fun encode(text: String): Matrix? {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val spec = VERSIONS.firstOrNull { payload.size <= it.maxByteCapacity } ?: return null
        val codewords = buildCodewords(payload, spec)
        val size = spec.version * 4 + 17

        val functionMask = BooleanArray(size * size)
        val baseModules = BooleanArray(size * size)

        drawFinderPattern(baseModules, functionMask, size, 0, 0)
        drawFinderPattern(baseModules, functionMask, size, size - 7, 0)
        drawFinderPattern(baseModules, functionMask, size, 0, size - 7)
        drawTimingPatterns(baseModules, functionMask, size)
        drawAlignmentPatterns(baseModules, functionMask, size, spec.alignmentPositions)
        reserveFormatInfo(functionMask, size)
        if (spec.version >= 7) {
            reserveVersionInfo(baseModules, functionMask, size, spec.version)
        }
        // Dark module
        setModule(baseModules, functionMask, size, 8, size - 8, true)

        placeDataBits(baseModules, functionMask, size, codewords)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules

        for (mask in 0 until 8) {
            val candidate = baseModules.copyOf()
            applyMask(candidate, functionMask, size, mask)
            applyFormatInfo(candidate, size, mask)
            val penalty = computePenalty(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        applyFormatInfo(bestModules, size, bestMask)
        return Matrix(size, bestModules)
    }

    fun toBitmap(text: String, pixelSize: Int): Bitmap? {
        val matrix = encode(text) ?: return null
        val quiet = 4
        val totalModules = matrix.size + quiet * 2
        val scale = maxOf(1, pixelSize / totalModules)
        val bmpSize = totalModules * scale
        val pixels = IntArray(bmpSize * bmpSize) { Color.WHITE }

        for (my in 0 until matrix.size) {
            for (mx in 0 until matrix.size) {
                if (matrix.get(mx, my)) {
                    val startX = (mx + quiet) * scale
                    val startY = (my + quiet) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (startY + dy) * bmpSize + startX
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = Color.BLACK
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, bmpSize, bmpSize, Bitmap.Config.RGB_565)
    }

    private fun buildCodewords(payload: ByteArray, spec: VersionSpec): IntArray {
        val totalDataBits = spec.totalDataCodewords * 8
        val bits = ArrayList<Int>(totalDataBits)

        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Byte mode = 0100
        pushBits(0b0100, 4)
        val lenBits = if (spec.version <= 9) 8 else 16
        pushBits(payload.size, lenBits)
        for (b in payload) {
            pushBits(b.toInt() and 0xFF, 8)
        }
        val terminator = minOf(4, totalDataBits - bits.size)
        repeat(terminator) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (bits.size < totalDataBits) {
            pushBits(padBytes[padIdx % 2], 8)
            padIdx++
        }

        val dataBytes = IntArray(spec.totalDataCodewords)
        for (i in dataBytes.indices) {
            var v = 0
            for (b in 0 until 8) {
                v = (v shl 1) or bits[i * 8 + b]
            }
            dataBytes[i] = v
        }

        val totalBlocks = spec.g1Blocks + spec.g2Blocks
        val dataBlocks = Array(totalBlocks) { IntArray(0) }
        val ecBlocks = Array(totalBlocks) { IntArray(0) }
        var offset = 0
        for (i in 0 until totalBlocks) {
            val len = if (i < spec.g1Blocks) spec.g1Data else spec.g2Data
            val block = dataBytes.copyOfRange(offset, offset + len)
            dataBlocks[i] = block
            ecBlocks[i] = rsRemainder(block, spec.ecPerBlock)
            offset += len
        }

        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        val out = IntArray(spec.totalCodewords)
        var outIdx = 0
        for (col in 0 until maxDataLen) {
            for (b in 0 until totalBlocks) {
                if (col < dataBlocks[b].size) out[outIdx++] = dataBlocks[b][col]
            }
        }
        for (col in 0 until spec.ecPerBlock) {
            for (b in 0 until totalBlocks) {
                out[outIdx++] = ecBlocks[b][col]
            }
        }
        return out
    }

    private fun setModule(m: BooleanArray, f: BooleanArray, size: Int, x: Int, y: Int, dark: Boolean) {
        if (x in 0 until size && y in 0 until size) {
            m[y * size + x] = dark
            f[y * size + x] = true
        }
    }

    private fun drawFinderPattern(m: BooleanArray, f: BooleanArray, size: Int, ox: Int, oy: Int) {
        for (dy in -1..7) {
            for (dx in -1..7) {
                val x = ox + dx
                val y = oy + dy
                if (x !in 0 until size || y !in 0 until size) continue
                val inBorder = dx == -1 || dx == 7 || dy == -1 || dy == 7
                val dark = !inBorder && (
                    dx == 0 || dx == 6 || dy == 0 || dy == 6 ||
                        (dx in 2..4 && dy in 2..4)
                    )
                setModule(m, f, size, x, y, dark)
            }
        }
    }

    private fun drawTimingPatterns(m: BooleanArray, f: BooleanArray, size: Int) {
        for (i in 8 until size - 8) {
            val dark = i % 2 == 0
            if (!f[6 * size + i]) setModule(m, f, size, i, 6, dark)
            if (!f[i * size + 6]) setModule(m, f, size, 6, i, dark)
        }
    }

    private fun drawAlignmentPatterns(m: BooleanArray, f: BooleanArray, size: Int, positions: IntArray) {
        for (cy in positions) {
            for (cx in positions) {
                if (f[cy * size + cx]) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dark = dx == -2 || dx == 2 || dy == -2 || dy == 2 || (dx == 0 && dy == 0)
                        setModule(m, f, size, cx + dx, cy + dy, dark)
                    }
                }
            }
        }
    }

    private fun reserveFormatInfo(f: BooleanArray, size: Int) {
        for (i in 0..8) {
            f[8 * size + i] = true
            f[i * size + 8] = true
        }
        for (i in 0 until 8) {
            f[8 * size + (size - 1 - i)] = true
            f[(size - 1 - i) * size + 8] = true
        }
    }

    private fun reserveVersionInfo(m: BooleanArray, f: BooleanArray, size: Int, version: Int) {
        var data = version shl 12
        var rem = data
        val poly = 0x1F25
        for (bit in 17 downTo 12) {
            if ((rem ushr bit) and 1 != 0) {
                rem = rem xor (poly shl (bit - 12))
            }
        }
        data = data or rem
        for (i in 0 until 18) {
            val dark = ((data ushr i) and 1) != 0
            val a = i / 3
            val b = size - 11 + (i % 3)
            setModule(m, f, size, a, b, dark)
            setModule(m, f, size, b, a, dark)
        }
    }

    private fun placeDataBits(m: BooleanArray, f: BooleanArray, size: Int, codewords: IntArray) {
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var x = size - 1
        var upward = true
        while (x > 0) {
            if (x == 6) x--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val col = x - dx
                    if (!f[y * size + col]) {
                        val dark = if (bitIdx < totalBits) {
                            val cw = codewords[bitIdx / 8]
                            ((cw ushr (7 - (bitIdx % 8))) and 1) != 0
                        } else {
                            false
                        }
                        m[y * size + col] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            x -= 2
        }
    }

    private fun applyMask(m: BooleanArray, f: BooleanArray, size: Int, mask: Int) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (f[y * size + x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (y / 2 + x / 3) % 2 == 0
                    5 -> ((x * y) % 2) + ((x * y) % 3) == 0
                    6 -> (((x * y) % 2) + ((x * y) % 3)) % 2 == 0
                    7 -> (((x + y) % 2) + ((x * y) % 3)) % 2 == 0
                    else -> false
                }
                if (invert) m[y * size + x] = !m[y * size + x]
            }
        }
    }

    private fun applyFormatInfo(m: BooleanArray, size: Int, mask: Int) {
        // Error correction level M = 00
        val format5 = (0b00 shl 3) or mask
        var rem = format5 shl 10
        val gen = 0x537
        for (bit in 14 downTo 10) {
            if ((rem ushr bit) and 1 != 0) {
                rem = rem xor (gen shl (bit - 10))
            }
        }
        val bits = ((format5 shl 10) or rem) xor 0x5412

        for (i in 0..5) {
            val dark = ((bits ushr i) and 1) != 0
            m[i * size + 8] = dark
        }
        m[7 * size + 8] = ((bits ushr 6) and 1) != 0
        m[8 * size + 8] = ((bits ushr 7) and 1) != 0
        m[8 * size + 7] = ((bits ushr 8) and 1) != 0
        for (i in 9..14) {
            val dark = ((bits ushr i) and 1) != 0
            m[8 * size + (14 - i)] = dark
        }

        for (i in 0..7) {
            val dark = ((bits ushr i) and 1) != 0
            m[8 * size + (size - 1 - i)] = dark
        }
        for (i in 8..14) {
            val dark = ((bits ushr i) and 1) != 0
            m[(size - 15 + i) * size + 8] = dark
        }
    }

    private fun computePenalty(m: BooleanArray, size: Int): Int {
        var penalty = 0
        // Rule 1: 5+ consecutive same-color modules
        for (y in 0 until size) {
            var run = 1
            var prev = m[y * size]
            for (x in 1 until size) {
                val cur = m[y * size + x]
                if (cur == prev) {
                    run++
                } else {
                    if (run >= 5) penalty += 3 + (run - 5)
                    prev = cur
                    run = 1
                }
            }
            if (run >= 5) penalty += 3 + (run - 5)
        }
        for (x in 0 until size) {
            var run = 1
            var prev = m[x]
            for (y in 1 until size) {
                val cur = m[y * size + x]
                if (cur == prev) {
                    run++
                } else {
                    if (run >= 5) penalty += 3 + (run - 5)
                    prev = cur
                    run = 1
                }
            }
            if (run >= 5) penalty += 3 + (run - 5)
        }
        // Rule 2: 2x2 blocks
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = m[y * size + x]
                if (c == m[y * size + x + 1] &&
                    c == m[(y + 1) * size + x] &&
                    c == m[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }
        // Rule 3: finder-like patterns
        for (y in 0 until size) {
            for (x in 0..size - 11) {
                if (matchesFinder11(m, size, x, y, horizontal = true)) penalty += 40
            }
        }
        for (x in 0 until size) {
            for (y in 0..size - 11) {
                if (matchesFinder11(m, size, x, y, horizontal = false)) penalty += 40
            }
        }
        // Rule 4: dark ratio
        var darkCount = 0
        for (v in m) if (v) darkCount++
        val percent = (darkCount * 100) / m.size
        val prev5 = (percent / 5) * 5
        val next5 = prev5 + 5
        val k = minOf(kotlin.math.abs(prev5 - 50) / 5, kotlin.math.abs(next5 - 50) / 5)
        penalty += k * 10
        return penalty
    }

    private fun matchesFinder11(m: BooleanArray, size: Int, x: Int, y: Int, horizontal: Boolean): Boolean {
        fun at(i: Int): Boolean = if (horizontal) m[y * size + x + i] else m[(y + i) * size + x]
        val p1 = at(0) && !at(1) && at(2) && at(3) && at(4) && !at(5) && at(6) &&
            !at(7) && !at(8) && !at(9) && !at(10)
        val p2 = !at(0) && !at(1) && !at(2) && !at(3) &&
            at(4) && !at(5) && at(6) && at(7) && at(8) && !at(9) && at(10)
        return p1 || p2
    }
}
