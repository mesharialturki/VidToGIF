package com.videoeditor.app.engine

import com.videoeditor.app.model.Project

/**
 * The project as the video effects see it while rendering.
 *
 * Effects (colour, text, stickers, green screen, layer positions) read their settings from here on
 * every frame, so changing a slider or dragging a layer updates the preview immediately, without
 * rebuilding the whole composition. Only structural changes (clips, timing) need a rebuild.
 */
class LiveProject(initial: Project) {
    @Volatile
    var project: Project = initial
}
