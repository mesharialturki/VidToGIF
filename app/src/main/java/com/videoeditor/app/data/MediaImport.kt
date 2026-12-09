package com.videoeditor.app.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import com.videoeditor.app.engine.MediaInfo
import com.videoeditor.app.engine.MediaProbe
import com.videoeditor.app.model.AudioKind
import com.videoeditor.app.model.AudioTrack
import com.videoeditor.app.model.Clip
import com.videoeditor.app.model.MediaKind
import com.videoeditor.app.model.OverlayVideo

/** Turns picked files into clips, overlays and audio tracks. */
object MediaImport {
    /** Keeps read access to a picked file after the app restarts, so drafts still open. */
    fun keepAccess(context: Context, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /**
     * Puts picked files in the order they were recorded (oldest first), so pieces of one recording
     * (like Snapchat's split clips) line up automatically. Files without a date keep their order.
     */
    fun chronological(context: Context, uris: List<Uri>): List<Uri> {
        val dated = uris.mapIndexed { index, uri -> Triple(uri, recordedAt(context, uri), index) }
        return dated.sortedWith(compareBy<Triple<Uri, Long?, Int>> { it.second ?: Long.MAX_VALUE }.thenBy { it.third }).map { it.first }
    }

    private fun recordedAt(context: Context, uri: Uri): Long? {
        val fromStore = runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0 } else null
            }
        }.getOrNull()
        if (fromStore != null) return fromStore
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::parseMediaDate)
            } finally {
                retriever.release()
            }
        }.getOrNull()
    }

    /** "20261208T190411.000Z" → epoch milliseconds. */
    private fun parseMediaDate(value: String): Long? = runCatching {
        val format = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        format.parse(value.take(15))?.time
    }.getOrNull()

    private fun probe(context: Context, uri: Uri): MediaInfo? {
        keepAccess(context, uri)
        return MediaProbe.probe(context, uri)
    }

    fun clip(context: Context, uri: Uri): Clip? {
        val info = probe(context, uri) ?: return null
        if (info.width == 0 || info.height == 0) return null
        return Clip(
            uri = uri.toString(),
            kind = info.kind,
            name = info.name,
            sourceDurationUs = info.durationUs,
            width = info.width,
            height = info.height,
            hasAudio = info.hasAudio,
        )
    }

    fun overlay(context: Context, uri: Uri, startUs: Long): OverlayVideo? {
        val info = probe(context, uri) ?: return null
        if (info.kind != MediaKind.VIDEO || info.width == 0) return null
        return OverlayVideo(
            startUs = startUs,
            uri = uri.toString(),
            name = info.name,
            sourceDurationUs = info.durationUs,
            width = info.width,
            height = info.height,
            hasAudio = info.hasAudio,
        )
    }

    fun audio(context: Context, uri: Uri, kind: AudioKind, startUs: Long): AudioTrack? {
        val info = probe(context, uri) ?: return null
        if (!info.hasAudio) return null
        return AudioTrack(kind = kind, uri = uri.toString(), name = info.name, sourceDurationUs = info.durationUs, startUs = startUs)
    }
}
