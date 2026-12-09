package com.videoeditor.app.model

/**
 * Undo/redo stack of whole project snapshots. Projects are immutable, so a snapshot is just a
 * reference: cheap to keep.
 */
class History(initial: Project, private val limit: Int = 100) {
    private val past = ArrayDeque<Project>()
    private val future = ArrayDeque<Project>()

    var current: Project = initial
        private set

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Records a new version. Does nothing if it equals the current one. */
    fun push(project: Project) {
        endGesture()
        if (project == current) return
        past.addLast(current)
        if (past.size > limit) past.removeFirst()
        future.clear()
        current = project
    }

    private var gestureStart: Project? = null

    /**
     * Starts a continuous change (dragging a slider or a layer). Intermediate versions are applied
     * with [replace]; [endGesture] then records the whole gesture as one undo step.
     */
    fun beginGesture() {
        if (gestureStart == null) gestureStart = current
    }

    /** Replaces the current version without creating an undo step. */
    fun replace(project: Project) {
        current = project
    }

    fun endGesture() {
        val start = gestureStart ?: return
        gestureStart = null
        if (start == current) return
        past.addLast(start)
        if (past.size > limit) past.removeFirst()
        future.clear()
    }

    fun undo(): Project? {
        val previous = past.removeLastOrNull() ?: return null
        future.addLast(current)
        current = previous
        return current
    }

    fun redo(): Project? {
        val next = future.removeLastOrNull() ?: return null
        past.addLast(current)
        current = next
        return current
    }
}
