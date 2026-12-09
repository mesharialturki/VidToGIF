package com.videoeditor.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** Encodes GIFs and decodes them again with a minimal reference decoder to check the result. */
class GifEncoderTest {
    private data class Frame(val delay: Int, val palette: ByteArray, val indices: IntArray)
    private data class Gif(val width: Int, val height: Int, val loops: Int?, val frames: List<Frame>)

    private fun decode(bytes: ByteArray): Gif {
        var pos = 0
        fun u8() = bytes[pos++].toInt() and 255
        fun u16() = u8() or (u8() shl 8)
        assertEquals("GIF89a", String(bytes, 0, 6)); pos = 6
        val width = u16(); val height = u16(); pos += 3
        val frames = mutableListOf<Frame>()
        var loops: Int? = null
        var delay = 0
        while (true) {
            when (u8()) {
                0x3B -> return Gif(width, height, loops, frames)
                0x21 -> {
                    val label = u8(); val size = u8(); val start = pos
                    if (label == 0xF9) delay = (bytes[start + 1].toInt() and 255) or ((bytes[start + 2].toInt() and 255) shl 8)
                    if (label == 0xFF && String(bytes, start, 11) == "NETSCAPE2.0") loops = (bytes[start + 13].toInt() and 255) or ((bytes[start + 14].toInt() and 255) shl 8)
                    pos = start + size
                    while (true) { val n = u8(); if (n == 0) break; pos += n }
                }
                0x2C -> {
                    pos += 4; val w = u16(); val h = u16(); val flags = u8()
                    val paletteSize = 3 shl ((flags and 7) + 1)
                    val palette = bytes.copyOfRange(pos, pos + paletteSize); pos += paletteSize
                    val minCode = u8()
                    val data = ByteArrayOutputStream()
                    while (true) { val n = u8(); if (n == 0) break; data.write(bytes, pos, n); pos += n }
                    frames += Frame(delay, palette, lzwDecode(data.toByteArray(), minCode, w * h))
                }
                else -> error("Unexpected block at ${pos - 1}")
            }
        }
    }

    private fun lzwDecode(data: ByteArray, minCode: Int, pixels: Int): IntArray {
        val clear = 1 shl minCode; val end = clear + 1
        var codeSize = minCode + 1
        var dict = mutableListOf<IntArray>()
        fun reset() { dict = MutableList(clear + 2) { if (it < clear) intArrayOf(it) else IntArray(0) }; codeSize = minCode + 1 }
        reset()
        val out = ArrayList<Int>(pixels)
        var bit = 0
        var previous: IntArray? = null
        while (bit + codeSize <= data.size * 8) {
            var code = 0
            for (i in 0 until codeSize) { code = code or (((data[bit shr 3].toInt() shr (bit and 7)) and 1) shl i); bit++ }
            if (code == clear) { reset(); previous = null; continue }
            if (code == end) break
            val entry = if (code < dict.size) dict[code] else previous!! + previous[0]
            entry.forEach { out += it }
            if (previous != null) dict += previous + entry[0]
            previous = entry
            if (dict.size == 1 shl codeSize && codeSize < 12) codeSize++
        }
        assertEquals(pixels, out.size)
        return out.toIntArray()
    }

    private fun image(w: Int, h: Int, color: (Int, Int) -> Int) = IntArray(w * h) { color(it % w, it / w) }
    private fun encode(w: Int, h: Int, frames: List<IntArray>, fps: Int, dither: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val enc = GifEncoder(out, w, h)
        val delays = GifEncoder.frameDelays(frames.size, fps)
        frames.forEachIndexed { i, f -> enc.addFrame(f, delays[i], dither) }
        enc.finish()
        return out.toByteArray()
    }

    @Test fun fewColoursRoundTripExactly() {
        val colors = intArrayOf(0xFF000000.toInt(), 0xFFF80000.toInt(), 0xFF00F800.toInt(), 0xFF0000F8.toInt(), 0xFFF8F8F8.toInt())
        val w = 97; val h = 61
        val pixels = image(w, h) { x, y -> colors[(x * 7 + y * 3) % colors.size] }
        val frame = decode(encode(w, h, listOf(pixels), 10, dither = false)).frames.single()
        pixels.forEachIndexed { i, p ->
            val idx = frame.indices[i]
            val rgb = (0..2).map { frame.palette[idx * 3 + it].toInt() and 255 }
            assertEquals(listOf(p shr 16 and 255, p shr 8 and 255, p and 255), rgb)
        }
    }

    @Test fun largeColourfulFramesStayClose() {
        val w = 320; val h = 240
        val pixels = image(w, h) { x, y -> (0xFF shl 24) or ((x * 255 / w) shl 16) or ((y * 255 / h) shl 8) or ((x + y) * 3 % 256) }
        for (dither in listOf(false, true)) {
            val frame = decode(encode(w, h, listOf(pixels), 10, dither)).frames.single()
            var error = 0L
            pixels.forEachIndexed { i, p ->
                val idx = frame.indices[i]
                error += abs((p shr 16 and 255) - (frame.palette[idx * 3].toInt() and 255)) +
                    abs((p shr 8 and 255) - (frame.palette[idx * 3 + 1].toInt() and 255)) +
                    abs((p and 255) - (frame.palette[idx * 3 + 2].toInt() and 255))
            }
            val mean = error.toDouble() / (w * h * 3)
            assertTrue("mean error $mean (dither=$dither)", mean < 12)
        }
    }

    @Test fun animationLoopsWithCorrectTiming() {
        val frames = (0 until 30).map { n -> image(8, 8) { _, _ -> (0xFF shl 24) or (n * 8 shl 16) } }
        val gif = decode(encode(8, 8, frames, 30, dither = true))
        assertEquals(0, gif.loops)
        assertEquals(30, gif.frames.size)
        assertEquals(100, gif.frames.sumOf { it.delay })
    }
}
