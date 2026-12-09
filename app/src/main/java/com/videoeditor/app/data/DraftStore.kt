package com.videoeditor.app.data

import android.content.Context
import com.videoeditor.app.model.Project
import com.videoeditor.app.model.ProjectJson
import java.io.File

/** Saves projects as JSON files in the app's private storage, so work is never lost. */
class DraftStore(context: Context) {
    private val dir = File(context.filesDir, "projects").apply { mkdirs() }

    private fun fileFor(id: String) = File(dir, "$id.json")

    /** Writes to a temporary file first, so a crash mid-save can't corrupt the draft. */
    fun save(project: Project) {
        val temp = File(dir, "${project.id}.json.tmp")
        temp.writeText(ProjectJson.toJson(project))
        if (!temp.renameTo(fileFor(project.id))) {
            fileFor(project.id).delete()
            temp.renameTo(fileFor(project.id))
        }
    }

    fun load(id: String): Project? = runCatching { ProjectJson.fromJson(fileFor(id).readText()) }.getOrNull()

    /** All drafts, most recently edited first. Drafts that can't be read are skipped. */
    fun list(): List<Project> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .mapNotNull { runCatching { ProjectJson.fromJson(it.readText()) }.getOrNull() }
        .filter { it.clips.isNotEmpty() }
        .sortedByDescending { it.updatedAt }

    fun delete(id: String) {
        fileFor(id).delete()
    }
}
