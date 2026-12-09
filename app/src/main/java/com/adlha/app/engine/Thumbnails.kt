package com.adlha.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.adlha.app.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Small pictures of video frames for the timeline and the drafts list, cached in memory. */
class Thumbnails(private val context: Context) {
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val retrievers = HashMap<String, MediaMetadataRetriever>()
    private val lock = Mutex()

    /** A frame near [timeUs], at most [sizePx] on its longest side. Times are bucketed to 0.25 s. */
    suspend fun frame(uri: String, kind: MediaKind, timeUs: Long, sizePx: Int = 160): Bitmap? {
        val bucket = timeUs / 250_000
        val key = "$uri@$bucket@$sizePx"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                cache.get(key) ?: load(uri, kind, bucket * 250_000, sizePx)?.also { cache.put(key, it) }
            }
        }
    }

    private fun load(uri: String, kind: MediaKind, timeUs: Long, sizePx: Int): Bitmap? = runCatching {
        if (kind == MediaKind.IMAGE) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))) { decoder, info, _ ->
                val scale = maxOf(info.size.width, info.size.height) / sizePx
                if (scale > 1) decoder.setTargetSampleSize(scale)
            }
        } else {
            val retriever = retrievers.getOrPut(uri) { MediaMetadataRetriever().apply { setDataSource(context, Uri.parse(uri)) } }
            // Some files have no key frame exactly at the start, so try nearby times and a plain decode too.
            sequenceOf(timeUs, timeUs + 500_000, timeUs + 1_000_000).firstNotNullOfOrNull { t ->
                runCatching { retriever.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, sizePx, sizePx) }.getOrNull()
                    ?: runCatching { retriever.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scaleDown(it, sizePx) } }.getOrNull()
            }
        }
    }.onFailure { retrievers.remove(uri)?.let { r -> runCatching { r.release() } } }.getOrNull()

    private fun scaleDown(frame: Bitmap, sizePx: Int): Bitmap {
        val scale = sizePx.toFloat() / maxOf(frame.width, frame.height)
        if (scale >= 1f) return frame
        return Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true)
            .also { if (it !== frame) frame.recycle() }
    }

    fun release() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
    }
}
