package com.videoeditor.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionTimingTest {
    private val project = TestData.project(3.0, 3.0).let { p ->
        ProjectEdits.updateClip(p, p.clips[1].id) { it.copy(transitionIn = Transition.FADE_BLACK) }
    }

    @Test fun strongestExactlyAtTheCut() {
        val at = TransitionTiming.activeAt(project, 3_000_000)!!
        assertEquals(1f, at.strength, 1e-4f)
        assertTrue(at.incoming)
    }

    @Test fun rampsOnBothSides() {
        val before = TransitionTiming.activeAt(project, 3_000_000 - Transition.HALF_DURATION_US / 2)!!
        val after = TransitionTiming.activeAt(project, 3_000_000 + Transition.HALF_DURATION_US / 2)!!
        assertEquals(0.5f, before.strength, 1e-3f)
        assertEquals(0.5f, after.strength, 1e-3f)
        assertTrue(!before.incoming && after.incoming)
    }

    @Test fun inactiveAwayFromCuts() {
        assertNull(TransitionTiming.activeAt(project, 1_000_000))
        assertNull(TransitionTiming.activeAt(project, 5_000_000))
    }

    @Test fun shortClipsGetShorterTransitions() {
        val short = TestData.project(0.2, 3.0).let { p -> ProjectEdits.updateClip(p, p.clips[1].id) { it.copy(transitionIn = Transition.SPIN) } }
        assertEquals(100_000L, TransitionTiming.halfDurationUs(short, 1))
    }
}
