package com.videoeditor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.videoeditor.app.data.MediaImport
import com.videoeditor.app.model.Clip
import java.io.File

/** Test media from androidTest/assets/media, copied to the app's cache so the app can read it. */
object TestMedia {
    val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val testAssets get() = InstrumentationRegistry.getInstrumentation().context.assets

    fun file(name: String): File {
        val out = File(context.cacheDir, "test-media/$name")
        if (!out.exists()) {
            out.parentFile!!.mkdirs()
            testAssets.open("media/$name").use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        return out
    }

    fun uri(name: String): Uri = Uri.fromFile(file(name))

    fun clip(name: String): Clip = MediaImport.clip(context, uri(name)) ?: error("Couldn't import $name")

    /** Screenshots and frames for humans to review; pulled from the device by CI. */
    val outputDir: File get() = File(context.getExternalFilesDir(null), "test-output").apply { mkdirs() }

    fun save(bitmap: Bitmap, name: String) {
        File(outputDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A solid-colour PNG for sticker tests. */
    fun solidPng(name: String, color: Int, w: Int = 200, h: Int = 200): Uri {
        val out = File(context.cacheDir, "test-media/$name.png")
        out.parentFile!!.mkdirs()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(out)
    }
}

/** Facts about an exported file, read back from disk like a gallery app would. */
class OutputVideo(val file: File) {
    private val retriever = MediaMetadataRetriever().apply { setDataSource(file.absolutePath) }
    private fun meta(key: Int) = retriever.extractMetadata(key)

    val durationMs: Long = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
    private val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
    private val rawWidth = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
    private val rawHeight = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
    val width = if (rotation % 180 == 0) rawWidth else rawHeight
    val height = if (rotation % 180 == 0) rawHeight else rawWidth
    val hasAudio = meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
    val frameCount: Int = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0

    val videoMime: String? = trackMime("video/")
    val audioMime: String? = trackMime("audio/")

    private fun trackMime(prefix: String): String? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }.firstOrNull { it?.startsWith(prefix) == true }
        } finally {
            extractor.release()
        }
    }

    /** The frame at [timeMs], upright and at the video's display size. */
    fun frame(timeMs: Long): Bitmap {
        var bmp = retriever.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
        if ((bmp.width > bmp.height) != (width > height) && rotation != 0) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        }
        return bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    fun release() = retriever.release()
}

/** Average colour (0 … 255 per channel) of a region given in fractions of the frame. */
fun Bitmap.mean(x0: Float, y0: Float, x1: Float, y1: Float): FloatArray {
    val sum = FloatArray(3)
    var n = 0
    val step = 2
    for (y in (y0 * height).toInt() until (y1 * height).toInt() step step) {
        for (x in (x0 * width).toInt() until (x1 * width).toInt() step step) {
            val c = getPixel(x, y)
            sum[0] += Color.red(c).toFloat(); sum[1] += Color.green(c).toFloat(); sum[2] += Color.blue(c).toFloat(); n++
        }
    }
    return FloatArray(3) { sum[it] / n }
}

fun FloatArray.luma() = 0.2126f * this[0] + 0.7152f * this[1] + 0.0722f * this[2]
fun FloatArray.saturation() = maxOrNull()!! - minOrNull()!!
fun FloatArray.fmt() = joinToString(",", "(", ")") { "%.0f".format(it) }

/** Lays labelled frames out in a grid, for reviewing filters by eye. */
fun contactSheet(frames: List<Pair<String, Bitmap>>, columns: Int = 4): Bitmap {
    val cellW = 320
    val cellH = (cellW * frames.first().second.height / frames.first().second.width) + 36
    val rows = (frames.size + columns - 1) / columns
    val sheet = Bitmap.createBitmap(cellW * columns, cellH * rows, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet).apply { drawColor(Color.rgb(5, 11, 30)) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 24f }
    frames.forEachIndexed { i, (label, bmp) ->
        val x = (i % columns) * cellW
        val y = (i / columns) * cellH
        canvas.drawBitmap(Bitmap.createScaledBitmap(bmp, cellW - 8, cellH - 40, true), x + 4f, y + 4f, null)
        canvas.drawText(label, x + 8f, y + cellH - 10f, paint)
    }
    return sheet
}
