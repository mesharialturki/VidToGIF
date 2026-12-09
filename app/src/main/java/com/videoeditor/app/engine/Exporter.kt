package com.videoeditor.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.videoeditor.app.model.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class Quality(val label: String, val bitsPerPixel: Float) {
    STANDARD("Standard", 0.07f),
    HIGH("High", 0.11f),
    MAX("Maximum", 0.16f),
}

data class VideoExportSettings(val shortSide: Int = 1080, val frameRate: Int = 30, val quality: Quality = Quality.HIGH)

data class GifExportSettings(val shortSide: Int = 480, val frameRate: Int = 15, val dither: Boolean = true)

/** A finished file in the app's cache, ready to be saved to the Gallery. */
data class ExportedFile(val file: File, val mimeType: String, val width: Int, val height: Int, val durationMs: Long)

/**
 * Renders a project to an MP4 (H.264 + AAC) or an animated GIF. Uses the same composition as the
 * preview, so the result matches what the user saw.
 */
@UnstableApi
class Exporter(private val context: Context) {
    private val factory = CompositionFactory(context, LayerBitmaps(context))
    private val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }

    /** Estimated output size in bytes, for the export screen. */
    fun estimateVideoBytes(project: Project, settings: VideoExportSettings): Long {
        val size = CompositionFactory.canvasSize(project, settings.shortSide)
        val videoBits = bitrate(size.width, size.height, settings).toLong() * project.durationUs / 1_000_000
        val audioBits = 192_000L * project.durationUs / 1_000_000
        return (videoBits + audioBits) / 8
    }

    suspend fun exportVideo(project: Project, settings: VideoExportSettings, onProgress: (Float) -> Unit): ExportedFile {
        val size = CompositionFactory.canvasSize(project, settings.shortSide)
        val composition = factory.build(
            project,
            LiveProject(project),
            RenderSpec(size.width, size.height, frameRate = settings.frameRate.takeIf { it < 60 }, forPreview = false),
        )
        val output = newFile("mp4")
        val result = transform(composition, output, bitrate(size.width, size.height, settings), onProgress)
        return ExportedFile(output, MimeTypes.VIDEO_MP4, size.width, size.height, result.approximateDurationMs)
    }

    suspend fun exportGif(project: Project, settings: GifExportSettings, onProgress: (Float) -> Unit): ExportedFile {
        val size = CompositionFactory.canvasSize(project, settings.shortSide)
        val composition = factory.build(
            project,
            LiveProject(project),
            RenderSpec(size.width, size.height, frameRate = settings.frameRate, includeAudio = false, forPreview = false),
        )
        // 1. Render the edit to a temporary, high-quality video at GIF size and frame rate.
        val temp = newFile("mp4")
        val gif = newFile("gif")
        try {
            val highBitrate = (size.width * size.height * settings.frameRate * 0.3f).toInt()
            transform(composition, temp, highBitrate) { onProgress(it * 0.4f) }
            // 2. Read every frame back and encode the GIF.
            withContext(Dispatchers.Default) { encodeGif(temp, gif, size.width, size.height, settings) { onProgress(0.4f + it * 0.6f) } }
        } finally {
            temp.delete()
        }
        return ExportedFile(gif, "image/gif", size.width, size.height, project.durationUs / 1000)
    }

    private fun encodeGif(video: File, gif: File, width: Int, height: Int, settings: GifExportSettings, onProgress: (Float) -> Unit) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(video.absolutePath)
            val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            check(frameCount > 0) { "The rendered video has no frames" }
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val delays = GifEncoder.frameDelays(frameCount, settings.frameRate)
            val pixels = IntArray(width * height)
            gif.outputStream().buffered().use { out ->
                val encoder = GifEncoder(out, width, height)
                for (i in 0 until frameCount) {
                    val frame = uprightFrame(retriever.getFrameAtIndex(i) ?: continue, rotation, width, height)
                    frame.getPixels(pixels, 0, width, 0, 0, width, height)
                    frame.recycle()
                    encoder.addFrame(pixels, delays[i], settings.dither)
                    onProgress((i + 1f) / frameCount)
                }
                encoder.finish()
            }
        } finally {
            retriever.release()
        }
    }

    /** Video frames may come back unrotated or at a slightly different size; fix both. */
    private fun uprightFrame(frame: Bitmap, rotation: Int, width: Int, height: Int): Bitmap {
        var bitmap = frame
        if (rotation != 0 && (bitmap.width > bitmap.height) != (width > height)) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                .also { if (it !== frame) frame.recycle() }
        }
        if (bitmap.width != width || bitmap.height != height || bitmap.config != Bitmap.Config.ARGB_8888) {
            val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true).copy(Bitmap.Config.ARGB_8888, false)
            bitmap.recycle()
            bitmap = scaled
        }
        return bitmap
    }

    /** Runs Transformer (on the main thread, as it requires) and reports progress 0 … 1. */
    private suspend fun transform(composition: Composition, output: File, bitrate: Int, onProgress: (Float) -> Unit): ExportResult =
        withContext(Dispatchers.Main) {
            coroutineScope {
                var transformer: Transformer? = null
                val poller = launch {
                    val holder = ProgressHolder()
                    while (true) {
                        delay(150)
                        if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                    }
                }
                try {
                    suspendCancellableCoroutine { continuation ->
                        val listener = object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                continuation.resume(exportResult)
                            }

                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                output.delete()
                                continuation.resumeWithException(exportException)
                            }
                        }
                        val encoders = DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                            .setEnableFallback(true)
                            .build()
                        transformer = Transformer.Builder(context)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .setEncoderFactory(encoders)
                            .addListener(listener)
                            .build()
                            .also { it.start(composition, output.absolutePath) }
                        continuation.invokeOnCancellation {
                            transformer?.cancel()
                            output.delete()
                        }
                    }
                } finally {
                    poller.cancel()
                    onProgress(1f)
                }
            }
        }

    private fun bitrate(width: Int, height: Int, settings: VideoExportSettings) =
        (width * height * settings.frameRate * settings.quality.bitsPerPixel).toInt().coerceIn(1_500_000, 80_000_000)

    private fun newFile(extension: String) = File(exportDir, "video-editor-${System.currentTimeMillis()}.$extension").apply { delete() }
}
