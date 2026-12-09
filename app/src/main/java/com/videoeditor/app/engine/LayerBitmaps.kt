package com.videoeditor.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.util.LruCache
import com.videoeditor.app.model.FontStyle
import com.videoeditor.app.model.Layer
import com.videoeditor.app.model.StickerLayer
import com.videoeditor.app.model.TextEffect
import com.videoeditor.app.model.TextLayer
import kotlin.math.ceil

/**
 * Draws text and stickers into bitmaps (the GPU then places them on the video). Bitmaps are drawn
 * large and cached by content, so they stay sharp at any size and are only redrawn when the text or
 * style changes.
 */
class LayerBitmaps(private val context: Context) {
    private val cache = object : LruCache<Any, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: Any, value: Bitmap) = value.byteCount
    }

    /** The bitmap for a layer, or null for layers that aren't drawn as bitmaps. */
    fun bitmapFor(layer: Layer): Bitmap? = when (layer) {
        is TextLayer -> cached(TextKey(layer.text, layer.font, layer.effect, layer.color, layer.accentColor)) { renderText(layer) }
        is StickerLayer -> when {
            layer.emoji != null -> cached("emoji:" + layer.emoji) { renderEmoji(layer.emoji) }
            layer.imageUri != null -> cached("image:" + layer.imageUri) { loadImage(layer.imageUri) }
            else -> null
        }
        else -> null
    }

    private data class TextKey(val text: String, val font: FontStyle, val effect: TextEffect, val color: Int, val accent: Int)

    @Synchronized
    private fun cached(key: Any, create: () -> Bitmap?): Bitmap? = cache.get(key) ?: create()?.also { cache.put(key, it) }

    private fun renderText(layer: TextLayer): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TEXT_SIZE_PX
            typeface = typefaceFor(layer.font)
            color = layer.color
        }
        val lines = layer.text.ifBlank { " " }.split('\n')
        val metrics = paint.fontMetrics
        val lineHeight = metrics.descent - metrics.ascent
        val textWidth = lines.maxOf { paint.measureText(it) }
        val pad = TEXT_SIZE_PX * when (layer.effect) {
            TextEffect.BOX -> 0.35f
            TextEffect.NEON -> 0.45f
            else -> 0.18f
        }
        val width = ceil(textWidth + pad * 2).toInt().coerceAtLeast(1)
        val height = ceil(lineHeight * lines.size + pad * 2).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centerX = width / 2f
        paint.textAlign = Paint.Align.CENTER
        fun drawLines(p: Paint) = lines.forEachIndexed { i, line ->
            canvas.drawText(line, centerX, pad - metrics.ascent + i * lineHeight, p)
        }

        when (layer.effect) {
            TextEffect.PLAIN -> drawLines(paint)
            TextEffect.OUTLINE -> {
                val stroke = Paint(paint).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = TEXT_SIZE_PX * 0.12f
                    strokeJoin = Paint.Join.ROUND
                    color = layer.accentColor
                }
                drawLines(stroke)
                drawLines(paint)
            }
            TextEffect.SHADOW -> {
                paint.setShadowLayer(TEXT_SIZE_PX * 0.08f, TEXT_SIZE_PX * 0.04f, TEXT_SIZE_PX * 0.05f, layer.accentColor)
                drawLines(paint)
            }
            TextEffect.BOX -> {
                val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = layer.accentColor }
                val radius = TEXT_SIZE_PX * 0.25f
                canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, box)
                drawLines(paint)
            }
            TextEffect.NEON -> {
                val glow = Paint(paint).apply {
                    color = layer.accentColor
                    maskFilter = BlurMaskFilter(TEXT_SIZE_PX * 0.25f, BlurMaskFilter.Blur.NORMAL)
                }
                drawLines(glow)
                drawLines(glow)
                drawLines(paint)
            }
        }
        return bitmap
    }

    private fun renderEmoji(emoji: String): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = EMOJI_SIZE_PX; textAlign = Paint.Align.CENTER }
        val metrics = paint.fontMetrics
        val size = ceil((metrics.descent - metrics.ascent) * 1.1f).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawText(emoji, size / 2f, size / 2f - (metrics.ascent + metrics.descent) / 2f, paint)
        return bitmap
    }

    private fun loadImage(uri: String): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_IMAGE_PX) decoder.setTargetSampleSize(ceil(longest / MAX_IMAGE_PX.toFloat()).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.copy(Bitmap.Config.ARGB_8888, false)
    }.getOrNull()

    companion object {
        const val TEXT_SIZE_PX = 120f
        const val EMOJI_SIZE_PX = 220f
        const val MAX_IMAGE_PX = 1024

        fun typefaceFor(font: FontStyle): Typeface = when (font) {
            FontStyle.SANS -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            FontStyle.BOLD -> Typeface.create("sans-serif", Typeface.BOLD)
            FontStyle.SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            FontStyle.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            FontStyle.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            FontStyle.HANDWRITING -> Typeface.create("cursive", Typeface.BOLD)
        }
    }
}
