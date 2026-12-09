package com.videoeditor.app.engine

import android.content.Context
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.videoeditor.app.model.MediaKind
import com.videoeditor.app.model.ProjectEdits

/** What we need to know about a picked file before it can be added to a project. */
data class MediaInfo(
    val kind: MediaKind,
    val durationUs: Long,
    /** Display size (rotation metadata applied). */
    val width: Int,
    val height: Int,
    val hasAudio: Boolean,
    val name: String,
)

object MediaProbe {
    /** Reads a video, photo or audio file. Returns null if this device can't read it. */
    fun probe(context: Context, uri: Uri): MediaInfo? = runCatching {
        val name = displayName(context, uri)
        val mime = context.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(uri.toString()).lowercase())
            ?: ""
        if (mime.startsWith("image/")) probeImage(context, uri, name) else probeMedia(context, uri, name)
    }.getOrNull()

    private fun probeMedia(context: Context, uri: Uri, name: String): MediaInfo? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun meta(key: Int) = retriever.extractMetadata(key)
            val durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            val hasVideo = meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            val hasAudio = meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            if (!hasVideo) {
                return if (hasAudio) MediaInfo(MediaKind.VIDEO, durationMs * 1000, 0, 0, true, name) else null
            }
            val w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val (dw, dh) = if (rotation % 180 == 0) w to h else h to w
            return MediaInfo(MediaKind.VIDEO, durationMs * 1000, dw, dh, hasAudio, name)
        } finally {
            retriever.release()
        }
    }

    private fun probeImage(context: Context, uri: Uri, name: String): MediaInfo {
        var width = 0
        var height = 0
        // Decoding (at a small size) applies the photo's orientation, unlike reading the header.
        val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            width = info.size.width
            height = info.size.height
            decoder.setTargetSampleSize(8)
        }
        val rotated = (small.width > small.height) != (width > height) && width != height
        small.recycle()
        if (rotated) width = height.also { height = width }
        return MediaInfo(MediaKind.IMAGE, ProjectEdits.DEFAULT_ITEM_US, width, height, false, name)
    }

    private fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
}
