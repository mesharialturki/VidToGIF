package com.videoeditor.app.engine

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Animated GIF encoder: a 256-colour palette per frame (median cut), optional Floyd–Steinberg
 * dithering, LZW compression. Pure Kotlin (pixels are ARGB ints), unit-tested on the JVM.
 */
class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int) {
    private val dictCode = ShortArray(MAX_CODES shl 8)
    private val dictGeneration = IntArray(MAX_CODES shl 8)
    private var generation = 0
    private var started = false

    /** Adds one frame. [argb] holds width × height pixels; [delayCs] is in 1/100 s. */
    fun addFrame(argb: IntArray, delayCs: Int, dither: Boolean = true) {
        require(argb.size == width * height) { "Frame has ${argb.size} pixels, expected ${width * height}" }
        if (!started) writeHeader()
        val (palette, indices) = quantize(argb, dither)
        // Graphic control extension: frame delay.
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x04, (delayCs and 255).toByte(), (delayCs shr 8 and 255).toByte(), 0, 0))
        // Image descriptor with a local 256-colour table.
        out.write(0x2C); writeShort(0); writeShort(0); writeShort(width); writeShort(height); out.write(0x87)
        out.write(palette)
        writeLzw(indices)
    }

    fun finish() {
        if (!started) writeHeader()
        out.write(0x3B)
        out.flush()
    }

    private fun writeHeader() {
        started = true
        out.write("GIF89a".toByteArray())
        writeShort(width); writeShort(height)
        out.write(0x70); out.write(0); out.write(0) // no global colour table
        // Loop forever.
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11)); out.write("NETSCAPE2.0".toByteArray())
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    private fun writeShort(v: Int) { out.write(v and 255); out.write(v shr 8 and 255) }

    /* --------------------------- Colour quantisation (median cut) --------------------------- */

    private fun key(r: Int, g: Int, b: Int) = (r shr 3 shl 10) or (g shr 3 shl 5) or (b shr 3)

    private class Box(val lo: Int, val hi: Int, val pixels: Long, val axis: Int, val score: Double)

    internal fun quantize(argb: IntArray, dither: Boolean): Pair<ByteArray, ByteArray> {
        val count = IntArray(32768); val sumR = LongArray(32768); val sumG = LongArray(32768); val sumB = LongArray(32768)
        for (p in argb) {
            val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            val k = key(r, g, b)
            count[k]++; sumR[k] += r.toLong(); sumG[k] += g.toLong(); sumB[k] += b.toLong()
        }
        val keys = (0 until 32768).filter { count[it] > 0 }.toIntArray()

        fun makeBox(lo: Int, hi: Int): Box {
            var rMin = 31; var rMax = 0; var gMin = 31; var gMax = 0; var bMin = 31; var bMax = 0; var pixels = 0L
            for (i in lo until hi) {
                val k = keys[i]; val r = k shr 10; val g = k shr 5 and 31; val b = k and 31
                if (r < rMin) rMin = r; if (r > rMax) rMax = r
                if (g < gMin) gMin = g; if (g > gMax) gMax = g
                if (b < bMin) bMin = b; if (b > bMax) bMax = b
                pixels += count[k]
            }
            val spans = doubleArrayOf((rMax - rMin) * 1.0, (gMax - gMin) * 1.25, (bMax - bMin) * 0.8)
            val axis = spans.indices.maxBy { spans[it] }
            return Box(lo, hi, pixels, axis, if (hi - lo < 2) -1.0 else pixels * spans[axis])
        }

        val boxes: MutableList<Box> = if (keys.size <= 256) {
            keys.indices.map { Box(it, it + 1, 0, 0, -1.0) }.toMutableList()
        } else {
            mutableListOf(makeBox(0, keys.size)).also { list ->
                while (list.size < 256) {
                    val best = list.indices.filter { list[it].score > 0 }.maxByOrNull { list[it].score } ?: break
                    val box = list[best]
                    val shift = intArrayOf(10, 5, 0)[box.axis]
                    val sorted = keys.copyOfRange(box.lo, box.hi).sortedBy { it shr shift and 31 }
                    sorted.forEachIndexed { i, k -> keys[box.lo + i] = k }
                    var seen = 0L
                    var split = box.lo + 1
                    for (i in box.lo until box.hi) {
                        seen += count[keys[i]]
                        if (seen >= box.pixels / 2) { split = i + 1; break }
                    }
                    split = split.coerceIn(box.lo + 1, box.hi - 1)
                    list[best] = makeBox(box.lo, split)
                    list += makeBox(split, box.hi)
                }
            }
        }

        val palette = ByteArray(768)
        val boxOfKey = IntArray(32768)
        boxes.forEachIndexed { index, box ->
            var n = 0L; var r = 0L; var g = 0L; var b = 0L
            for (i in box.lo until box.hi) {
                val k = keys[i]; n += count[k]; r += sumR[k]; g += sumG[k]; b += sumB[k]; boxOfKey[k] = index
            }
            if (n > 0) { palette[index * 3] = (r / n).toByte(); palette[index * 3 + 1] = (g / n).toByte(); palette[index * 3 + 2] = (b / n).toByte() }
        }

        val indices = ByteArray(argb.size)
        if (!dither) {
            for (i in argb.indices) { val p = argb[i]; indices[i] = boxOfKey[key(p shr 16 and 255, p shr 8 and 255, p and 255)].toByte() }
            return palette to indices
        }

        val paletteSize = boxes.size
        val nearestCache = IntArray(32768) { -1 }
        fun pal(i: Int) = palette[i].toInt() and 255
        fun nearest(r: Float, g: Float, b: Float): Int {
            var bestIndex = 0; var bestDistance = Float.MAX_VALUE
            for (p in 0 until paletteSize) {
                val dr = r - pal(p * 3); val dg = g - pal(p * 3 + 1); val db = b - pal(p * 3 + 2)
                val d = dr * dr * 2 + dg * dg * 4 + db * db * 3
                if (d < bestDistance) { bestDistance = d; bestIndex = p }
            }
            return bestIndex
        }
        var errors = FloatArray((width + 2) * 3)
        var nextErrors = FloatArray((width + 2) * 3)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x; val e = (x + 1) * 3; val p = argb[i]
                val r = ((p shr 16 and 255) + errors[e]).coerceIn(0f, 255f)
                val g = ((p shr 8 and 255) + errors[e + 1]).coerceIn(0f, 255f)
                val b = ((p and 255) + errors[e + 2]).coerceIn(0f, 255f)
                val k = key(r.toInt(), g.toInt(), b.toInt())
                var index = nearestCache[k]
                if (index < 0) { index = nearest(r, g, b); nearestCache[k] = index }
                indices[i] = index.toByte()
                val er = (r - pal(index * 3)) * DITHER; val eg = (g - pal(index * 3 + 1)) * DITHER; val eb = (b - pal(index * 3 + 2)) * DITHER
                errors[e + 3] += er * 7 / 16; errors[e + 4] += eg * 7 / 16; errors[e + 5] += eb * 7 / 16
                nextErrors[e - 3] += er * 3 / 16; nextErrors[e - 2] += eg * 3 / 16; nextErrors[e - 1] += eb * 3 / 16
                nextErrors[e] += er * 5 / 16; nextErrors[e + 1] += eg * 5 / 16; nextErrors[e + 2] += eb * 5 / 16
                nextErrors[e + 3] += er / 16; nextErrors[e + 4] += eg / 16; nextErrors[e + 5] += eb / 16
            }
            val swap = errors; errors = nextErrors; nextErrors = swap; nextErrors.fill(0f)
        }
        return palette to indices
    }

    /* ----------------------------------- LZW compression ----------------------------------- */

    private fun writeLzw(indices: ByteArray) {
        val clear = 256; val end = 257
        var codeSize = 9; var nextCode = 258
        generation++
        val packed = ByteArrayOutputStream(indices.size / 2 + 1024)
        var bits = 0; var bitCount = 0
        fun emit(code: Int) {
            bits = bits or (code shl bitCount); bitCount += codeSize
            while (bitCount >= 8) { packed.write(bits and 255); bits = bits ushr 8; bitCount -= 8 }
        }
        emit(clear)
        var prefix = indices[0].toInt() and 255
        for (i in 1 until indices.size) {
            val symbol = indices[i].toInt() and 255
            val k = (prefix shl 8) or symbol
            if (dictGeneration[k] == generation) { prefix = dictCode[k].toInt(); continue }
            emit(prefix)
            if (nextCode == MAX_CODES) {
                emit(clear); nextCode = 258; codeSize = 9; generation++
            } else {
                if (nextCode >= 1 shl codeSize) codeSize++
                dictCode[k] = nextCode.toShort(); dictGeneration[k] = generation; nextCode++
            }
            prefix = symbol
        }
        emit(prefix); emit(end)
        if (bitCount > 0) packed.write(bits and 255)

        out.write(8) // minimum code size
        val data = packed.toByteArray()
        var offset = 0
        while (offset < data.size) {
            val size = minOf(255, data.size - offset)
            out.write(size); out.write(data, offset, size); offset += size
        }
        out.write(0)
    }

    companion object {
        private const val MAX_CODES = 4096
        private const val DITHER = 0.72f

        /** Per-frame delays in 1/100 s that add up exactly (e.g. 30 fps → 3, 3, 4, …). */
        fun frameDelays(frameCount: Int, fps: Int): IntArray =
            IntArray(frameCount) { i -> Math.round((i + 1) * 100.0 / fps).toInt() - Math.round(i * 100.0 / fps).toInt() }
    }
}
