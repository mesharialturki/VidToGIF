package com.videoeditor.app.model

import com.videoeditor.app.model.TestData.clip
import com.videoeditor.app.model.TestData.project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectEditsTest {
    private val s = US_PER_SECOND

    @Test fun durationIsSumOfTrimmedClipsAtTheirSpeed() {
        val p = project(4.0, 6.0).let { ProjectEdits.updateClip(it, it.clips[1].id) { c -> c.copy(speed = 2f) } }
        assertEquals(4 * s + 3 * s, p.durationUs)
        assertEquals(listOf(0L, 4 * s), p.clipStartsUs)
    }

    @Test fun splitCutsTheClipUnderThePlayhead() {
        val p = ProjectEdits.splitAt(project(4.0, 6.0), 7 * s)
        assertEquals(3, p.clips.size)
        assertEquals(10 * s, p.durationUs)
        assertEquals(3 * s, p.clips[1].trimEndUs)
        assertEquals(3 * s, p.clips[2].trimStartUs)
        assertNotEquals(p.clips[1].id, p.clips[2].id)
    }

    @Test fun splitRespectsSpeed() {
        val sped = project(10.0).let { ProjectEdits.updateClip(it, it.clips[0].id) { c -> c.copy(speed = 2f) } } // 5 s on the timeline
        val p = ProjectEdits.splitAt(sped, 2 * s)
        assertEquals(4 * s, p.clips[0].trimEndUs) // 2 s of timeline = 4 s of source at 2×
        assertEquals(5 * s, p.durationUs)
    }

    @Test fun splitTooCloseToAnEdgeDoesNothing() {
        val p = project(4.0)
        assertSame(p, ProjectEdits.splitAt(p, 50_000))
        assertSame(p, ProjectEdits.splitAt(p, 4 * s - 50_000))
    }

    @Test fun trimIsClampedToTheSource() {
        val c = clip(5.0)
        val trimmed = ProjectEdits.trimClip(c, -3 * s, 9 * s)
        assertEquals(0L, trimmed.trimStartUs)
        assertEquals(5 * s, trimmed.trimEndUs)
        val tiny = ProjectEdits.trimClip(c, 2 * s, 2 * s)
        assertEquals(ProjectEdits.MIN_DURATION_US, tiny.trimEndUs - tiny.trimStartUs)
    }

    @Test fun photosCanBeExtendedUpToTheLimit() {
        val photo = clip(3.0).copy(kind = MediaKind.IMAGE)
        assertEquals(20 * s, ProjectEdits.trimClip(photo, 0, 20 * s).trimEndUs)
        assertEquals(ProjectEdits.MAX_PHOTO_US, ProjectEdits.trimClip(photo, 0, 999 * s).trimEndUs)
    }

    @Test fun moveDuplicateDelete() {
        var p = project(1.0, 2.0, 3.0)
        val (a, b, c) = p.clips
        p = ProjectEdits.moveClip(p, c.id, -1)
        assertEquals(listOf(a.id, c.id, b.id), p.clips.map { it.id })
        p = ProjectEdits.duplicateClip(p, a.id)
        assertEquals(4, p.clips.size)
        assertEquals(a.uri, p.clips[1].uri)
        p = ProjectEdits.deleteClip(p, a.id)
        assertEquals(3, p.clips.size)
    }

    @Test fun firstClipNeverKeepsATransition() {
        var p = project(2.0, 2.0)
        p = ProjectEdits.updateClip(p, p.clips[1].id) { it.copy(transitionIn = Transition.FADE_BLACK) }
        p = ProjectEdits.moveClip(p, p.clips[1].id, -1)
        assertEquals(Transition.NONE, p.clips[0].transitionIn)
    }

    @Test fun layersAreShortenedOrRemovedWhenTheVideoGetsShorter() {
        var p = project(5.0, 5.0)
        p = ProjectEdits.addText(p, 4 * s, "late").first
        p = ProjectEdits.addText(p, 8 * s, "very late").first
        p = ProjectEdits.deleteClip(p, p.clips[1].id) // now 5 s long
        assertEquals(1, p.textLayers.size)
        assertEquals(5 * s, p.textLayers[0].endUs)
    }

    @Test fun layerTimingStaysInsideTheVideo() {
        val p = ProjectEdits.addText(project(10.0), 2 * s, "hi").first
        val layer = p.textLayers[0]
        assertEquals(2 * s, layer.startUs)
        assertEquals(5 * s, layer.endUs)
        val moved = ProjectEdits.moveLayer(layer, 9 * s, p.durationUs)
        assertEquals(7 * s, moved.startUs) // keeps its 3 s length inside 10 s
        val resized = ProjectEdits.setLayerTiming(layer, 1 * s, 30 * s, p.durationUs)
        assertEquals(10 * s, resized.endUs)
    }

    @Test fun transformWithoutKeyframesMovesTheWholeLayer() {
        val layer = TextLayer(startUs = 0, endUs = 5 * s, text = "x")
        val moved = ProjectEdits.setLayerTransform(layer, Transform(x = 0.2f), 3 * s)
        assertEquals(0.2f, moved.transform.x)
        assertTrue(moved.keyframes.isEmpty())
    }

    @Test fun transformWithKeyframesRecordsAKeyframeAtThePlayhead() {
        val layer = ProjectEdits.toggleKeyframe(TextLayer(startUs = 1 * s, endUs = 6 * s, text = "x"), 1 * s)
        assertEquals(1, layer.keyframes.size)
        val moved = ProjectEdits.setLayerTransform(layer, Transform(x = 0.9f), 4 * s)
        assertEquals(2, moved.keyframes.size)
        assertEquals(3 * s, moved.keyframes[1].timeUs) // relative to layer start
        val removed = ProjectEdits.toggleKeyframe(ProjectEdits.toggleKeyframe(moved, 4 * s), 1 * s)
        assertTrue(removed.keyframes.isEmpty())
        assertEquals(0.5f, removed.transform.x) // keeps the pose of the last keyframe removed (the one at 1 s)
    }

    @Test fun audioIsTrimmedToTheVideo() {
        val p = ProjectEdits.addAudio(project(10.0), AudioTrack(kind = AudioKind.MUSIC, uri = "m", sourceDurationUs = 60 * s, startUs = 4 * s))
        assertEquals(6 * s, p.audioTracks[0].durationUs)
    }

    @Test fun overlayIsTrimmedToTheVideo() {
        val overlay = OverlayVideo(startUs = 8 * s, uri = "o", sourceDurationUs = 10 * s, width = 100, height = 100)
        val p = ProjectEdits.addOverlayVideo(project(10.0), overlay)
        assertEquals(10 * s, p.overlayVideos[0].endUs)
    }

    @Test fun applyLookToAllCopiesFilterAndAdjustments() {
        var p = project(1.0, 1.0)
        p = ProjectEdits.updateClip(p, p.clips[0].id) { it.copy(filter = "bw", adjust = Adjustments(warmth = 0.5f)) }
        p = ProjectEdits.applyLookToAll(p, p.clips[0])
        assertTrue(p.clips.all { it.filter == "bw" && it.adjust.warmth == 0.5f })
    }
}
