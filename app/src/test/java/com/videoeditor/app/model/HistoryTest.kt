package com.videoeditor.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val p0 = TestData.project(1.0)
    private val p1 = p0.copy(name = "one")
    private val p2 = p0.copy(name = "two")

    @Test fun undoRedo() {
        val h = History(p0)
        h.push(p1); h.push(p2)
        assertEquals(p1, h.undo()); assertEquals(p0, h.undo())
        assertFalse(h.canUndo)
        assertEquals(p1, h.redo())
        h.push(p0.copy(name = "branch"))
        assertFalse(h.canRedo)
    }

    @Test fun aGestureIsOneUndoStep() {
        val h = History(p0)
        h.beginGesture()
        repeat(10) { h.replace(p0.copy(name = "drag $it")) }
        h.endGesture()
        assertTrue(h.canUndo)
        assertEquals(p0, h.undo())
        assertFalse(h.canUndo)
    }

    @Test fun pushingTheSameProjectAddsNothing() {
        val h = History(p0)
        h.push(p0)
        assertFalse(h.canUndo)
    }
}
