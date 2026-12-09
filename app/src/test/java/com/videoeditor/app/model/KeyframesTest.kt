package com.videoeditor.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyframesTest {
    private val a = Transform(x = 0f, width = 0.2f, rotation = 0f)
    private val b = Transform(x = 1f, width = 0.6f, rotation = 90f)
    private val frames = listOf(Keyframe(1_000_000, a), Keyframe(3_000_000, b))

    @Test fun noKeyframesUsesBase() = assertEquals(a, Keyframes.interpolate(emptyList(), a, 5))

    @Test fun holdsBeforeFirstAndAfterLast() {
        assertEquals(a, Keyframes.interpolate(frames, Transform(), 0))
        assertEquals(b, Keyframes.interpolate(frames, Transform(), 9_000_000))
    }

    @Test fun halfwayIsHalfwayWithEasing() {
        val mid = Keyframes.interpolate(frames, Transform(), 2_000_000)
        assertEquals(0.5f, mid.x, 1e-4f)
        assertEquals(0.4f, mid.width, 1e-4f)
        assertEquals(45f, mid.rotation, 1e-3f)
        val early = Keyframes.interpolate(frames, Transform(), 1_500_000)
        assertEquals(0.125f, early.x, 1e-4f) // ease-in: slower at the start
    }

    @Test fun putReplacesNearbyKeyframe() {
        val updated = Keyframes.put(frames, 1_010_000, b)
        assertEquals(2, updated.size)
        assertEquals(b, updated[0].transform)
    }
}
