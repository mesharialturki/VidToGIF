package com.videoeditor.app.ui.editor

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Diamond
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.videoeditor.app.editor.EditorViewModel
import com.videoeditor.app.editor.ExportState
import com.videoeditor.app.editor.Panel
import com.videoeditor.app.editor.Selection
import com.videoeditor.app.model.Keyframes
import com.videoeditor.app.ui.components.formatTime
import com.videoeditor.app.ui.theme.AppColors

@UnstableApi
@Composable
fun EditorScreen(viewModel: EditorViewModel, onHome: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showExport by remember { mutableStateOf(false) }

    // System pickers
    val clipsPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { if (it.isNotEmpty()) viewModel.addClips(it) }
    val overlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::addOverlayVideo) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::addImageSticker) }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::addMusic) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startVoiceover()
    }
    val pickers = remember {
        EditorPickers(
            addClips = { clipsPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            addOverlay = { overlayPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
            addImageSticker = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            addMusic = { musicPicker.launch(arrayOf("audio/*")) },
            recordVoiceover = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) viewModel.startVoiceover()
                else micPermission.launch(Manifest.permission.RECORD_AUDIO)
            },
        )
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            viewModel.clearMessage()
            snackbar.showSnackbar(it)
        }
    }

    BackHandler {
        when {
            state.isRecording -> viewModel.stopVoiceover()
            state.panel != Panel.NONE -> viewModel.closePanel()
            state.selection != Selection.None -> viewModel.select(Selection.None)
            else -> { viewModel.saveNow(); onHome() }
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopBar(
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                onHome = { viewModel.saveNow(); onHome() },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onExport = { viewModel.pause(); showExport = true },
            )
            PreviewArea(viewModel, state, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp))
            PlaybackBar(viewModel, onAddClips = pickers.addClips)
            Timeline(viewModel, state, Modifier.height(timelineHeight(state)))
            if (state.panel != Panel.NONE) EditorPanel(viewModel, state, pickers)
            Box(Modifier.fillMaxWidth().background(AppColors.Surface)) {
                EditorToolbar(viewModel, state, pickers)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp))
    }

    if (showExport) {
        ExportSheet(viewModel, onDismiss = { showExport = false }, onStart = { showExport = false })
    }
    when (val export = state.export) {
        is ExportState.Running -> ExportProgressDialog(export, onCancel = viewModel::cancelExport)
        is ExportState.Done -> ExportDoneDialog(export, onDismiss = viewModel::dismissExport)
        is ExportState.Failed -> ExportFailedDialog(export.message, onDismiss = viewModel::dismissExport)
        ExportState.Idle -> Unit
    }
}

/** Enough room for every track, within limits. */
private fun timelineHeight(state: com.videoeditor.app.editor.EditorUiState) = run {
    val p = state.project
    val rows = p.overlayVideos.size + p.stickerLayers.size + p.textLayers.size + p.audioTracks.size
    (96 + rows.coerceAtMost(4) * 34).dp
}

@Composable
private fun TopBar(canUndo: Boolean, canRedo: Boolean, onHome: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onExport: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onHome).padding(horizontal = 10.dp, vertical = 8.dp).testTag("editor:home"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Home, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Home", style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.testTag("editor:undo")) { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo") }
        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.testTag("editor:redo")) { Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo") }
        Spacer(Modifier.width(6.dp))
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).background(AppColors.Gradient).clickable(role = Role.Button, onClick = onExport)
                .padding(horizontal = 16.dp, vertical = 9.dp).testTag("editor:export"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.FileUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Export", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Time, play/pause, keyframe button (for a selected layer) and "add clips". */
@UnstableApi
@Composable
private fun PlaybackBar(viewModel: EditorViewModel, onAddClips: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${formatTime(state.positionUs)} / ${formatTime(state.project.durationUs)}",
            style = MaterialTheme.typography.labelMedium,
            color = AppColors.TextDim,
            modifier = Modifier.weight(1f).testTag("editor:time"),
        )
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).background(Color.White).clickable(role = Role.Button, onClick = viewModel::togglePlay).testTag("editor:play"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                tint = Color(0xFF04122B),
            )
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            val layer = viewModel.selectedLayer
            if (layer != null) {
                val hasKeyframe = Keyframes.keyframeNear(layer.keyframes, state.positionUs - layer.startUs) != null
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = viewModel::toggleKeyframe).padding(horizontal = 10.dp, vertical = 6.dp).testTag("editor:keyframe"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (hasKeyframe) Icons.Filled.Diamond else Icons.Outlined.Diamond, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (hasKeyframe) "Keyframe" else "Add keyframe", style = MaterialTheme.typography.labelSmall, color = AppColors.Accent)
                }
            } else {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onAddClips).padding(horizontal = 10.dp, vertical = 6.dp).testTag("editor:add-clips"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add clips", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
