package com.videoeditor.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import com.videoeditor.app.editor.EditorViewModel
import com.videoeditor.app.editor.ExportFormat
import com.videoeditor.app.editor.ExportState
import com.videoeditor.app.engine.CompositionFactory
import com.videoeditor.app.engine.GallerySaver
import com.videoeditor.app.engine.GifExportSettings
import com.videoeditor.app.engine.Quality
import com.videoeditor.app.engine.VideoExportSettings
import com.videoeditor.app.ui.components.Chip
import com.videoeditor.app.ui.components.ChipRow
import com.videoeditor.app.ui.components.formatBytes
import com.videoeditor.app.ui.components.formatTime
import com.videoeditor.app.ui.theme.AppColors
import kotlin.math.roundToInt

private val VIDEO_RESOLUTIONS = listOf(720 to "720p", 1080 to "1080p HD", 1440 to "2K", 2160 to "4K")
private val GIF_SIZES = listOf(320 to "Small", 480 to "Medium", 720 to "Large")

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun ExportSheet(viewModel: EditorViewModel, onDismiss: () -> Unit, onStart: () -> Unit) {
    val project = viewModel.project
    var format by remember { mutableStateOf(ExportFormat.VIDEO) }
    var video by remember { mutableStateOf(VideoExportSettings()) }
    var gif by remember { mutableStateOf(GifExportSettings()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = AppColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp).testTag("export:sheet")) {
            Text("Export", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(12.dp))
            ChipRow {
                Chip("Video (MP4)", format == ExportFormat.VIDEO, { format = ExportFormat.VIDEO })
                Chip("GIF", format == ExportFormat.GIF, { format = ExportFormat.GIF })
            }
            val info: String
            if (format == ExportFormat.VIDEO) {
                Label("Resolution")
                ChipRow { VIDEO_RESOLUTIONS.forEach { (side, label) -> Chip(label, video.shortSide == side, { video = video.copy(shortSide = side) }) } }
                Label("Frame rate")
                ChipRow { listOf(24, 30, 60).forEach { fps -> Chip("$fps fps", video.frameRate == fps, { video = video.copy(frameRate = fps) }) } }
                Label("Quality")
                ChipRow { Quality.entries.forEach { q -> Chip(q.label, video.quality == q, { video = video.copy(quality = q) }) } }
                val size = CompositionFactory.canvasSize(project, video.shortSide)
                info = "${size.width} × ${size.height} · ${formatTime(project.durationUs)} · ≈ ${formatBytes(viewModel.estimateVideoBytes(video))} · with sound"
            } else {
                Label("Size")
                ChipRow { GIF_SIZES.forEach { (side, label) -> Chip(label, gif.shortSide == side, { gif = gif.copy(shortSide = side) }) } }
                Label("Frame rate")
                ChipRow { listOf(10, 15, 20).forEach { fps -> Chip("$fps fps", gif.frameRate == fps, { gif = gif.copy(frameRate = fps) }) } }
                val size = CompositionFactory.canvasSize(project, gif.shortSide)
                val frames = (project.durationUs / 1_000_000f * gif.frameRate).roundToInt()
                info = "${size.width} × ${size.height} · $frames frames · no sound (GIFs can't have sound)"
            }
            Text(
                info,
                color = AppColors.TextDim,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp).fillMaxWidth().background(AppColors.SurfaceHigh, RoundedCornerShape(12.dp)).padding(12.dp).testTag("export:info"),
            )
            Button(
                onClick = { viewModel.export(format, video, gif); onStart() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp).testTag("export:start"),
            ) {
                Text(if (format == ExportFormat.VIDEO) "Export video" else "Export GIF", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = AppColors.TextDim, modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp))
}

@Composable
fun ExportProgressDialog(state: ExportState.Running, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(if (state.format == ExportFormat.VIDEO) "Exporting video…" else "Creating GIF…") },
        text = {
            Column(Modifier.testTag("export:progress")) {
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Text("${(state.progress * 100).roundToInt()}% · keep the app open")
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel, modifier = Modifier.testTag("export:cancel")) { Text("Cancel") } },
    )
}

@Composable
fun ExportDoneDialog(state: ExportState.Done, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val album = if (state.format == ExportFormat.VIDEO) "Movies › ${GallerySaver.ALBUM}" else "Pictures › ${GallerySaver.ALBUM}"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved to your Gallery ✓") },
        text = {
            Text(
                "${if (state.format == ExportFormat.VIDEO) "Video" else "GIF"} · ${state.width} × ${state.height} · ${formatBytes(state.sizeBytes)}\n" +
                    "Album: $album",
                modifier = Modifier.testTag("export:done"),
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { runCatching { context.startActivity(GallerySaver.openIntent(state.uri, state.mimeType)) } }, modifier = Modifier.testTag("export:open")) { Text("Open") }
                OutlinedButton(onClick = { runCatching { context.startActivity(GallerySaver.shareIntent(state.uri, state.mimeType)) } }, modifier = Modifier.testTag("export:share")) { Text("Share") }
                Button(onClick = onDismiss, modifier = Modifier.testTag("export:close")) { Text("Done") }
            }
        },
    )
}

@Composable
fun ExportFailedDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export didn't finish") },
        text = { Text("Something went wrong: $message\n\nTry a lower resolution or frame rate.") },
        confirmButton = { Button(onClick = onDismiss) { Text("OK") } },
    )
}
