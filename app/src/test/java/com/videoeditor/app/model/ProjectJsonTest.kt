package com.videoeditor.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectJsonTest {
    @Test fun everyFieldSurvivesARoundTrip() {
        val clip = TestData.clip(5.0).copy(
            kind = MediaKind.IMAGE, trimStartUs = 100, trimEndUs = 4_000_000, speed = 1.5f, volume = 0.4f, rotation = 90,
            flipHorizontal = true, flipVertical = true, filter = "noir", filterStrength = 0.7f,
            adjust = Adjustments(0.1f, -0.2f, 0.3f, -0.4f, 0.5f), transitionIn = Transition.SPIN,
        )
        val keyframes = listOf(Keyframe(500_000, Transform(0.1f, 0.2f, 0.3f, 45f, 0.5f)))
        val project = Project(
            name = "Trip",
            clips = listOf(clip),
            textLayers = listOf(TextLayer(startUs = 1, endUs = 2, text = "Hi\nthere", font = FontStyle.SERIF, effect = TextEffect.NEON, color = 0x11223344, accentColor = 0x55667788, keyframes = keyframes)),
            stickerLayers = listOf(StickerLayer(startUs = 3, endUs = 4, emoji = "🔥"), StickerLayer(startUs = 3, endUs = 4, imageUri = "content://img")),
            overlayVideos = listOf(OverlayVideo(startUs = 5, uri = "content://o", name = "green", sourceDurationUs = 9, width = 640, height = 360, trimEndUs = 8, volume = 0.3f, chromaKey = ChromaKey(0xFF0000FF.toInt(), 0.6f, 0.2f), keyframes = keyframes)),
            audioTracks = listOf(AudioTrack(kind = AudioKind.VOICEOVER, uri = "file:///v.m4a", name = "Voice", sourceDurationUs = 99, startUs = 7, trimStartUs = 1, trimEndUs = 50, volume = 0.8f, fadeInUs = 10, fadeOutUs = 20)),
            canvas = Canvas(Aspect.SQUARE, Background.BLACK, fill = true),
        )
        assertEquals(project, ProjectJson.fromJson(ProjectJson.toJson(project)))
    }

    @Test fun missingFieldsUseDefaults() {
        val json = """{"id":"x","clips":[{"id":"c","uri":"u","sourceDurationUs":1000000,"width":10,"height":20}]}"""
        val p = ProjectJson.fromJson(json)
        assertEquals(1f, p.clips[0].speed)
        assertEquals(Filters.NONE, p.clips[0].filter)
        assertEquals(Canvas(), p.canvas)
    }
}
