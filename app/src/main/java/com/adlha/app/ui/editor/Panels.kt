package com.adlha.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.adlha.app.editor.EditorUiState
import com.adlha.app.editor.EditorViewModel
import com.adlha.app.editor.Panel
import com.adlha.app.model.Adjustments
import com.adlha.app.model.Aspect
import com.adlha.app.model.Background
import com.adlha.app.model.ChromaKey
import com.adlha.app.model.Filters
import com.adlha.app.model.FontStyle
import com.adlha.app.model.Keyframes
import com.adlha.app.model.OverlayVideo
import com.adlha.app.model.TextEffect
import com.adlha.app.model.TextLayer
import com.adlha.app.model.Transition
import com.adlha.app.ui.components.Chip
import com.adlha.app.ui.components.ChipRow
import com.adlha.app.ui.components.LabeledSlider
import com.adlha.app.ui.components.PanelHeader
import com.adlha.app.ui.components.formatTime
import com.adlha.app.ui.theme.AppColors
import kotlin.math.roundToInt

/** The tool panel currently open above the toolbar. */
@UnstableApi
@Composable
fun EditorPanel(viewModel: EditorViewModel, state: EditorUiState, pickers: EditorPickers) {
    val done = viewModel::closePanel
    Column(Modifier.fillMaxWidth().background(AppColors.Surface).padding(bottom = 10.dp).testTag("panel:${state.panel}")) {
        when (state.panel) {
            Panel.NONE -> Unit
            Panel.SPEED -> SpeedPanel(viewModel, state, done)
            Panel.VOLUME -> VolumePanel(viewModel, state, done)
            Panel.FILTERS -> FiltersPanel(viewModel, state, done)
            Panel.ADJUST -> AdjustPanel(viewModel, state, done)
            Panel.TRANSITION -> TransitionPanel(viewModel, state, done)
            Panel.CANVAS -> CanvasPanel(viewModel, state, done)
            Panel.TEXT -> TextPanel(viewModel, state, done)
            Panel.TEXT_STYLE -> TextStylePanel(viewModel, state, done)
            Panel.STICKERS -> StickersPanel(viewModel, pickers, done)
            Panel.AUDIO -> AudioPanel(viewModel, state, pickers, done)
            Panel.FADE -> FadePanel(viewModel, state, done)
            Panel.GREEN_SCREEN -> GreenScreenPanel(viewModel, state, done)
            Panel.OPACITY -> OpacityPanel(viewModel, state, done)
        }
    }
}

/** Calls [set] while sliding (live preview) and turns the whole slide into one undo step. */
@UnstableApi
@Composable
private fun GestureSlider(
    viewModel: EditorViewModel,
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    set: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    LabeledSlider(
        label = label,
        value = value,
        range = range,
        valueText = valueText,
        onValueChange = {
            if (!dragging) { dragging = true; viewModel.beginGesture() }
            set(it)
        },
        onFinished = { dragging = false; viewModel.endGesture() },
    )
}

/* ---------------------------------------- Clip panels ---------------------------------------- */

@UnstableApi
@Composable
private fun SpeedPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val clip = state.selectedClip ?: return
    PanelHeader("Speed", done)
    GestureSlider(viewModel, "Speed", clip.speed, 0.25f..4f, "%.2f×".format(clip.speed)) { v ->
        viewModel.updateSelectedClip(final = false) { it.copy(speed = (v * 20).roundToInt() / 20f) }
    }
    ChipRow {
        listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 4f).forEach { s ->
            Chip("${if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()}×", clip.speed == s, { viewModel.updateSelectedClip { it.copy(speed = s) } })
        }
    }
    Text(
        "New length: ${formatTime(clip.durationUs)}",
        style = MaterialTheme.typography.labelMedium,
        color = AppColors.TextDim,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
}

@UnstableApi
@Composable
private fun VolumePanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    PanelHeader("Volume", done)
    val clip = state.selectedClip
    val overlay = state.selectedLayer as? OverlayVideo
    val audio = state.selectedAudio
    val volume = clip?.volume ?: overlay?.volume ?: audio?.volume ?: return
    fun set(v: Float, final: Boolean) {
        when {
            clip != null -> viewModel.updateSelectedClip(final) { it.copy(volume = v) }
            overlay != null -> viewModel.updateSelectedLayer(final) { (it as OverlayVideo).copy(volume = v) }
            audio != null -> viewModel.updateSelectedAudio(final) { it.copy(volume = v) }
        }
    }
    GestureSlider(viewModel, "Volume", volume, 0f..1f, "${(volume * 100).roundToInt()}%") { set(it, final = false) }
    ChipRow {
        Chip("Mute", volume == 0f, { set(0f, true) })
        Chip("50%", volume == 0.5f, { set(0.5f, true) })
        Chip("100%", volume == 1f, { set(1f, true) })
    }
}

/** Turns our column-major 4×4 colour matrix into a Compose colour filter (for filter thumbnails). */
private fun composeColorMatrix(m: FloatArray) = ColorMatrix(
    FloatArray(20) { i ->
        val row = i / 5
        val col = i % 5
        when {
            row == 3 -> if (col == 3) 1f else 0f
            col == 4 -> m[12 + row] * 255f
            col == 3 -> 0f
            else -> m[col * 4 + row]
        }
    },
)

@UnstableApi
@Composable
private fun FiltersPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val clip = state.selectedClip ?: return
    PanelHeader("Filters", done)
    val thumb by produceState<Bitmap?>(null, clip.uri) { value = viewModel.thumbnails.frame(clip.uri, clip.kind, clip.trimStartUs, 120) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Filters.presets.forEach { preset ->
            val selected = clip.filter == preset.id
            Column(
                Modifier
                    .width(68.dp)
                    .clickable(role = Role.RadioButton) { viewModel.updateSelectedClip { it.copy(filter = preset.id, filterStrength = 1f) } }
                    .testTag("filter:${preset.id}"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(if (selected) 2.5.dp else 0.dp, if (selected) AppColors.Accent else Color.Transparent, RoundedCornerShape(12.dp))
                        .background(AppColors.SurfaceHigh),
                ) {
                    thumb?.let {
                        Image(
                            it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().testTag("filter-thumb"),
                            colorFilter = ColorFilter.colorMatrix(composeColorMatrix(Filters.matrix(preset.id, 1f, Adjustments()))),
                        )
                    }
                }
                Text(preset.name, style = MaterialTheme.typography.labelSmall, color = if (selected) AppColors.Text else AppColors.TextDim)
            }
        }
    }
    if (clip.filter != Filters.NONE) {
        Spacer(Modifier.height(6.dp))
        GestureSlider(viewModel, "Strength", clip.filterStrength, 0f..1f, "${(clip.filterStrength * 100).roundToInt()}%") { v ->
            viewModel.updateSelectedClip(final = false) { it.copy(filterStrength = v) }
        }
    }
    ApplyToAllButton(viewModel)
}

@UnstableApi
@Composable
private fun ApplyToAllButton(viewModel: EditorViewModel) {
    if (viewModel.project.clips.size < 2) return
    OutlinedButton(onClick = viewModel::applyLookToAll, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("apply-all")) {
        Text("Apply to all clips")
    }
}

private enum class AdjustKind(val label: String, val get: (Adjustments) -> Float, val set: (Adjustments, Float) -> Adjustments) {
    BRIGHTNESS("Brightness", { it.brightness }, { a, v -> a.copy(brightness = v) }),
    CONTRAST("Contrast", { it.contrast }, { a, v -> a.copy(contrast = v) }),
    SATURATION("Saturation", { it.saturation }, { a, v -> a.copy(saturation = v) }),
    WARMTH("Warmth", { it.warmth }, { a, v -> a.copy(warmth = v) }),
    TINT("Tint", { it.tint }, { a, v -> a.copy(tint = v) }),
}

@UnstableApi
@Composable
private fun AdjustPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val clip = state.selectedClip ?: return
    var kind by remember { mutableStateOf(AdjustKind.BRIGHTNESS) }
    PanelHeader("Adjust", done)
    ChipRow {
        AdjustKind.entries.forEach { k ->
            val v = k.get(clip.adjust)
            Chip(if (v == 0f) k.label else "${k.label} ${signed(v)}", kind == k, { kind = k })
        }
    }
    Spacer(Modifier.height(4.dp))
    val value = kind.get(clip.adjust)
    GestureSlider(viewModel, kind.label, value, -1f..1f, signed(value)) { v ->
        viewModel.updateSelectedClip(final = false) { it.copy(adjust = kind.set(it.adjust, (v * 100).roundToInt() / 100f)) }
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.updateSelectedClip { it.copy(adjust = Adjustments()) } }) { Text("Reset") }
        if (viewModel.project.clips.size > 1) OutlinedButton(onClick = viewModel::applyLookToAll) { Text("Apply to all clips") }
    }
}

private fun signed(v: Float): String {
    val n = (v * 100).roundToInt()
    return if (n > 0) "+$n" else "$n"
}

@UnstableApi
@Composable
private fun TransitionPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val clip = state.selectedClip ?: return
    val index = state.project.clips.indexOf(clip)
    PanelHeader("Transition into clip ${index + 1}", done)
    if (index <= 0) {
        Text("The first clip has no transition. Select a later clip, or tap the + button between two clips on the timeline.", color = AppColors.TextDim, modifier = Modifier.padding(16.dp))
        return
    }
    ChipRow {
        Transition.entries.forEach { t -> Chip(t.label, clip.transitionIn == t, { viewModel.setTransition(clip.id, t) }) }
    }
    OutlinedButton(onClick = { viewModel.applyTransitionToAll(clip.transitionIn) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("Apply to all cuts")
    }
}

@UnstableApi
@Composable
private fun CanvasPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val canvas = state.project.canvas
    PanelHeader("Canvas", done)
    SectionLabel("Shape")
    ChipRow { Aspect.entries.forEach { a -> Chip(a.label, canvas.aspect == a, { viewModel.setCanvas(canvas.copy(aspect = a)) }) } }
    SectionLabel("Clips")
    ChipRow {
        Chip("Fit whole clip", !canvas.fill, { viewModel.setCanvas(canvas.copy(fill = false)) })
        Chip("Fill (crop)", canvas.fill, { viewModel.setCanvas(canvas.copy(fill = true)) })
    }
    if (!canvas.fill) {
        SectionLabel("Background")
        ChipRow { Background.entries.forEach { b -> Chip(b.label, canvas.background == b, { viewModel.setCanvas(canvas.copy(background = b)) }) } }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = AppColors.TextDim, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
}

/* ---------------------------------------- Text ---------------------------------------- */

@UnstableApi
@Composable
private fun TextPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val layer = state.selectedLayer as? TextLayer ?: return
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    PanelHeader("Text") {
        keyboard?.hide()
        focus.clearFocus()
        done()
    }
    OutlinedTextField(
        value = layer.text,
        onValueChange = { text -> viewModel.updateText { it.copy(text = text) } },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("text:input"),
        placeholder = { Text("Type your text") },
        minLines = 1,
        maxLines = 3,
    )
}

val PALETTE = listOf(
    0xFFFFFFFF, 0xFF111111, 0xFFFFD60A, 0xFFFF3D7F, 0xFF3DDCFF, 0xFF7CFF6B, 0xFFB26BFF, 0xFFFF8A3D, 0xFF3B82F6, 0xFFEF4444,
).map { it.toInt() }

@UnstableApi
@Composable
private fun TextStylePanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val layer = state.selectedLayer as? TextLayer ?: return
    PanelHeader("Style", done)
    ChipRow { FontStyle.entries.forEach { f -> Chip(f.label, layer.font == f, { viewModel.updateText { it.copy(font = f) } }) } }
    Spacer(Modifier.height(6.dp))
    ChipRow { TextEffect.entries.forEach { e -> Chip(e.label, layer.effect == e, { viewModel.updateText { it.copy(effect = e) } }) } }
    SectionLabel("Text colour")
    Swatches(layer.color) { c -> viewModel.updateText { it.copy(color = c) } }
    if (layer.effect != TextEffect.PLAIN) {
        SectionLabel(
            when (layer.effect) {
                TextEffect.OUTLINE -> "Outline colour"
                TextEffect.SHADOW -> "Shadow colour"
                TextEffect.BOX -> "Box colour"
                TextEffect.NEON -> "Glow colour"
                TextEffect.PLAIN -> ""
            },
        )
        Swatches(layer.accentColor) { c -> viewModel.updateText { it.copy(accentColor = c) } }
    }
}

@Composable
private fun Swatches(selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PALETTE.forEach { c ->
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (c == selected) 3.dp else 1.dp, if (c == selected) AppColors.Accent else Color(0x55FFFFFF), CircleShape)
                    .clickable(role = Role.RadioButton) { onPick(c) },
            )
        }
    }
}

/* ---------------------------------------- Stickers ---------------------------------------- */

val EMOJIS = listOf(
    "😂", "😍", "🥰", "😎", "🤩", "😭", "😡", "🤯", "🥳", "😴", "🤔", "😱",
    "❤️", "🔥", "✨", "⭐", "💯", "👍", "👏", "🙌", "💪", "🎉", "🎂", "🎁",
    "😺", "🐶", "🦋", "🌈", "☀️", "🌙", "⚡", "❄️", "🌸", "🍕", "☕", "⚽",
    "🚀", "✈️", "🏖️", "📍", "🎵", "📸", "💬", "❓", "❗", "✅", "➡️", "⬆️",
)

@UnstableApi
@Composable
private fun StickersPanel(viewModel: EditorViewModel, pickers: EditorPickers, done: () -> Unit) {
    PanelHeader("Stickers", done)
    OutlinedButton(onClick = pickers.addImageSticker, modifier = Modifier.padding(horizontal = 16.dp).testTag("sticker:gallery")) {
        Icon(Icons.Default.Image, null)
        Spacer(Modifier.width(8.dp))
        Text("Picture from gallery")
    }
    LazyVerticalGrid(columns = GridCells.Adaptive(48.dp), modifier = Modifier.fillMaxWidth().height(170.dp).padding(horizontal = 12.dp)) {
        items(EMOJIS) { emoji ->
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { viewModel.addEmoji(emoji) }.testTag("emoji:$emoji"),
                contentAlignment = Alignment.Center,
            ) { Text(emoji, style = MaterialTheme.typography.headlineMedium) }
        }
    }
}

@UnstableApi
@Composable
private fun OpacityPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val layer = state.selectedLayer ?: return
    PanelHeader("Opacity", done)
    val opacity = Keyframes.transformAt(layer, state.positionUs).opacity
    GestureSlider(viewModel, "Opacity", opacity, 0f..1f, "${(opacity * 100).roundToInt()}%") { v -> viewModel.setSelectedLayerOpacity(v, final = false) }
    if (layer.keyframes.isNotEmpty()) {
        Text("This layer has keyframes, so the opacity is saved at the playhead.", color = AppColors.TextDim, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

/* ---------------------------------------- Green screen ---------------------------------------- */

@UnstableApi
@Composable
private fun GreenScreenPanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val overlay = state.selectedLayer as? OverlayVideo ?: return
    val key = overlay.chromaKey
    PanelHeader("Green screen", done)
    ChipRow {
        Chip("Off", key == null, { viewModel.setChromaKey(null) })
        Chip("Remove green", key != null && key.color == GREEN, { viewModel.setChromaKey((key ?: ChromaKey()).copy(color = GREEN)) })
        Chip("Remove blue", key != null && key.color == BLUE, { viewModel.setChromaKey((key ?: ChromaKey()).copy(color = BLUE)) })
    }
    if (key != null) {
        Spacer(Modifier.height(4.dp))
        GestureSlider(viewModel, "Strength", key.strength, 0f..1f, "${(key.strength * 100).roundToInt()}%") { v -> viewModel.setChromaKey(key.copy(strength = v), final = false) }
        GestureSlider(viewModel, "Softness", key.softness, 0f..1f, "${(key.softness * 100).roundToInt()}%") { v -> viewModel.setChromaKey(key.copy(softness = v), final = false) }
    } else {
        Text("Turn this on for videos filmed in front of a green or blue screen: that colour becomes see-through.", color = AppColors.TextDim, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

private val GREEN = 0xFF00FF00.toInt()
private val BLUE = 0xFF0000FF.toInt()

/* ---------------------------------------- Audio ---------------------------------------- */

@UnstableApi
@Composable
private fun AudioPanel(viewModel: EditorViewModel, state: EditorUiState, pickers: EditorPickers, done: () -> Unit) {
    PanelHeader("Audio", done)
    if (state.isRecording) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.FiberManualRecord, null, tint = AppColors.Recording)
            Spacer(Modifier.width(8.dp))
            Text("Recording… ${formatTime((state.positionUs - state.recordingStartUs).coerceAtLeast(0))}", modifier = Modifier.weight(1f))
            Button(
                onClick = viewModel::stopVoiceover,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Recording),
                modifier = Modifier.testTag("voice:stop"),
            ) {
                Icon(Icons.Default.Stop, null)
                Spacer(Modifier.width(6.dp))
                Text("Stop")
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = pickers.addMusic, modifier = Modifier.weight(1f).testTag("audio:music")) {
            Icon(Icons.Default.LibraryMusic, null)
            Spacer(Modifier.width(6.dp))
            Text("Add music")
        }
        Button(onClick = pickers.recordVoiceover, modifier = Modifier.weight(1f).testTag("audio:voice")) {
            Icon(Icons.Default.Mic, null)
            Spacer(Modifier.width(6.dp))
            Text("Voiceover")
        }
    }
    val allMuted = state.project.clips.all { it.volume == 0f }
    OutlinedButton(
        onClick = { viewModel.commit { p -> p.copy(clips = p.clips.map { it.copy(volume = if (allMuted) 1f else 0f) }) } },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("audio:mute-original"),
    ) {
        Icon(Icons.AutoMirrored.Filled.VolumeOff, null)
        Spacer(Modifier.width(6.dp))
        Text(if (allMuted) "Turn original sound back on" else "Mute original sound")
    }
    Text(
        "Voiceover records from the playhead while the video plays. Use headphones for the best sound.",
        color = AppColors.TextDim,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@UnstableApi
@Composable
private fun FadePanel(viewModel: EditorViewModel, state: EditorUiState, done: () -> Unit) {
    val track = state.selectedAudio ?: return
    PanelHeader("Fade", done)
    val maxFade = (track.durationUs / 2 / 1_000_000f).coerceIn(0.1f, 5f)
    GestureSlider(viewModel, "Fade in", track.fadeInUs / 1_000_000f, 0f..maxFade, "%.1f s".format(track.fadeInUs / 1_000_000f)) { v ->
        viewModel.updateSelectedAudio(final = false) { it.copy(fadeInUs = (v * 10).roundToInt() * 100_000L) }
    }
    GestureSlider(viewModel, "Fade out", track.fadeOutUs / 1_000_000f, 0f..maxFade, "%.1f s".format(track.fadeOutUs / 1_000_000f)) { v ->
        viewModel.updateSelectedAudio(final = false) { it.copy(fadeOutUs = (v * 10).roundToInt() * 100_000L) }
    }
}
