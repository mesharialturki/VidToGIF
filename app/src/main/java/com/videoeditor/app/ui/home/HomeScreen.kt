package com.videoeditor.app.ui.home

import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.videoeditor.app.engine.Thumbnails
import com.videoeditor.app.model.Project
import com.videoeditor.app.ui.components.formatTime
import com.videoeditor.app.ui.theme.AppColors

@Composable
fun HomeScreen(viewModel: HomeViewModel, onOpenProject: (String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = 100)) { uris ->
        viewModel.create(uris, onOpenProject)
    }
    var confirmDelete by remember { mutableStateOf<Project?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); viewModel.clearMessage() }
    }

    Box(Modifier.fillMaxSize().background(AppColors.PageGlow)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Video Editor", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                Text("Edit, merge and style your videos.", color = AppColors.TextDim)
                Spacer(Modifier.height(20.dp))
                NewProjectCard {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                Spacer(Modifier.height(16.dp))
                Text("Your projects", style = MaterialTheme.typography.titleMedium)
            }
            if (state.drafts.isEmpty()) {
                item {
                    Text(
                        "No projects yet. Tap New project to pick videos and photos — select several to join them into one video.",
                        color = AppColors.TextDim,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
            items(state.drafts, key = { it.id }) { project ->
                DraftCard(project, viewModel.thumbnails, onOpen = { onOpenProject(project.id) }, onDelete = { confirmDelete = project })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        if (state.isCreating) {
            Box(Modifier.fillMaxSize().background(Color(0xCC030818)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AppColors.Accent)
                    Spacer(Modifier.height(12.dp))
                    Text("Opening your videos…")
                }
            }
        }
    }

    confirmDelete?.let { project ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this project?") },
            text = { Text("\"${project.name}\" will be removed from this app. Videos you saved to your Gallery stay there.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(project.id); confirmDelete = null }, modifier = Modifier.testTag("confirm:delete")) {
                    Text("Delete", color = AppColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NewProjectCard(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(AppColors.Gradient)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(22.dp)
            .testTag("home:new"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.size(16.dp))
        Column {
            Text("New project", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text("Pick videos and photos", color = Color(0xDDFFFFFF))
        }
    }
}

@Composable
private fun DraftCard(project: Project, thumbnails: Thumbnails, onOpen: () -> Unit, onDelete: () -> Unit) {
    val first = project.clips.first()
    val thumb by produceState<Bitmap?>(null, first.uri) {
        value = thumbnails.frame(first.uri, first.kind, first.trimStartUs, 240)
    }
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AppColors.Surface)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(10.dp)
            .testTag("draft:${project.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(AppColors.SurfaceHigh), contentAlignment = Alignment.Center) {
            val bitmap = thumb
            if (bitmap != null) {
                Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Default.Movie, contentDescription = null, tint = AppColors.TextDim)
            }
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${formatTime(project.durationUs)} · ${project.clips.size} clip${if (project.clips.size == 1) "" else "s"}",
                color = AppColors.TextDim,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Edited " + DateUtils.getRelativeTimeSpanString(project.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                color = AppColors.TextDim,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Project options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Delete") },
                    leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
    }
}
