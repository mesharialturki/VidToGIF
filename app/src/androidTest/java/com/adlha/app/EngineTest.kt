package com.adlha.app

import android.graphics.Color
import android.provider.MediaStore
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adlha.app.TestMedia.clip
import com.adlha.app.engine.Exporter
import com.adlha.app.engine.GallerySaver
import com.adlha.app.engine.GifExportSettings
import com.adlha.app.engine.Quality
import com.adlha.app.engine.VideoExportSettings
import com.adlha.app.model.Adjustments
import com.adlha.app.model.Aspect
import com.adlha.app.model.AudioKind
import com.adlha.app.model.Background
import com.adlha.app.model.Canvas
import com.adlha.app.model.ChromaKey
import com.adlha.app.model.Filters
import com.adlha.app.model.Keyframe
import com.adlha.app.model.MediaKind
import com.adlha.app.model.OverlayVideo
import com.adlha.app.model.Project
import com.adlha.app.model.ProjectEdits
import com.adlha.app.model.StickerLayer
import com.adlha.app.model.TextEffect
import com.adlha.app.model.TextLayer
import com.adlha.app.model.Transform
import com.adlha.app.model.Transition
import com.adlha.app.data.MediaImport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Exports real files on the device and checks what came out: length, size, sound, and the actual
 * pixels of frames. Frames are also saved for a human to review.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val exporter = Exporter(TestMedia.context)

    private fun export(project: Project, shortSide: Int = 360, fps: Int = 30): OutputVideo = runBlocking {
        OutputVideo(exporter.exportVideo(project, VideoExportSettings(shortSide, fps, Quality.HIGH)) {}.file)
    }

    private fun assertNear(expected: Long, actual: Long, tolerance: Long, what: String) =
        assertTrue("$what: expected ≈$expected, got $actual", abs(expected - actual) <= tolerance)

    /* ------------------------------------- Real phone videos ------------------------------------- */

    @Test fun yourTwoRealVideosMergeIntoOneFullHdVideoWithSound() {
        val h264 = clip("real-h264-1072x1920.mp4")
        val hevc = clip("real-hevc-oneplus.mp4")
        assertEquals(1072, h264.width); assertEquals(1920, h264.height)
        assertEquals(1080, hevc.width); assertEquals(1920, hevc.height)
        val project = Project(clips = listOf(h264, hevc))

        val out = export(project, shortSide = 1080)
        assertNear(24_280, out.durationMs, 400, "merged duration (ms)")
        assertEquals(1080, out.width) // 1072×1920 is snapped to an exact 9:16 frame
        assertEquals(1920, out.height)
        assertTrue("has sound", out.hasAudio)
        assertEquals("video/avc", out.videoMime)
        assertEquals("audio/mp4a-latm", out.audioMime)
        val first = out.frame(6_000)
        val second = out.frame(18_000)
        TestMedia.save(first, "real-merge-06s")
        TestMedia.save(second, "real-merge-18s")
        assertTrue("first clip visible", first.mean(0f, 0f, 1f, 1f).luma() > 8)
        assertTrue("second clip visible", second.mean(0f, 0f, 1f, 1f).luma() > 8)

        // Saving puts it in the Gallery.
        val uri = GallerySaver.save(TestMedia.context, out.file, "video/mp4", "test-merge.mp4")
        TestMedia.context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)!!.use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(out.file.length(), c.getLong(0))
            assertTrue(c.getString(1).contains("Adlha"))
        }
        TestMedia.context.contentResolver.delete(uri, null, null)
        out.release()
    }

    @Test fun realVideosAreOrderedByRecordingTime() {
        // The OnePlus clip was recorded a day after the H.264 one.
        val ordered = MediaImport.chronological(TestMedia.context, listOf(TestMedia.uri("real-hevc-oneplus.mp4"), TestMedia.uri("real-h264-1072x1920.mp4")))
        assertEquals("real-h264-1072x1920.mp4", ordered.first().lastPathSegment)
    }

    /* ------------------------------------- Timeline edits ------------------------------------- */

    @Test fun splitTrimAndSpeedGiveTheRightLength() {
        var p = Project(clips = listOf(clip("patches.mp4"), clip("landscape.mp4")))
        p = ProjectEdits.splitAt(p, 1_000_000)
        p = ProjectEdits.updateClip(p, p.clips[1].id) { it.copy(speed = 2f) } // 1 s → 0.5 s
        p = ProjectEdits.updateClip(p, p.clips[2].id) { ProjectEdits.trimClip(it, 500_000, 1_500_000) } // 1 s
        val expectedUs = 1_000_000 + (p.clips[1].trimEndUs - p.clips[1].trimStartUs) / 2 + 1_000_000
        assertEquals(expectedUs, p.durationUs)
        val out = export(p)
        assertNear(expectedUs / 1000, out.durationMs, 150, "duration")
        out.release()
    }

    @Test fun photosBecomeClips() {
        val photo = clip("photo.jpg")
        assertEquals(MediaKind.IMAGE, photo.kind)
        assertEquals(1200, photo.width)
        val out = export(Project(clips = listOf(photo, clip("patches.mp4"))))
        assertNear(5_000, out.durationMs, 200, "duration")
        assertTrue(out.frame(1_000).mean(0.2f, 0.2f, 0.8f, 0.8f).luma() > 20)
        out.release()
    }

    @Test fun veryShortAndSixtyFpsClips() {
        val short = clip("very-short.mp4")
        assertNear(500_000, short.sourceDurationUs, 60_000, "short clip")
        val sixty = clip("sixty-fps.mp4")
        val out60 = export(Project(clips = listOf(sixty, short)), fps = 60)
        assertNear(2_500, out60.durationMs, 150, "duration")
        assertTrue("60 fps keeps frames (${out60.frameCount})", out60.frameCount >= 130)
        out60.release()
        val out30 = export(Project(clips = listOf(sixty)), fps = 30)
        assertTrue("30 fps drops frames (${out30.frameCount})", out30.frameCount in 50..70)
        out30.release()
    }

    @Test fun phoneRotationMetadataIsRespected() {
        val rotated = clip("rotated-phone.mp4") // stored 1280×360 landscape, shown portrait
        assertEquals(360, rotated.width)
        assertEquals(1280, rotated.height)
        val out = export(Project(clips = listOf(rotated)))
        assertTrue("portrait output ${out.width}×${out.height}", out.height > out.width)
        val frame = out.frame(1_000)
        TestMedia.save(frame, "rotation")
        val top = frame.mean(0.2f, 0.05f, 0.8f, 0.35f)
        val bottom = frame.mean(0.2f, 0.65f, 0.8f, 0.95f)
        // The source's left (red) and right (blue) halves become top and bottom.
        assertTrue("top ${top.fmt()} vs bottom ${bottom.fmt()}", abs((top[0] - top[2]) - (bottom[0] - bottom[2])) > 200)
        out.release()

        val turned = export(Project(clips = listOf(rotated.copy(rotation = 90))))
        assertTrue("user rotation makes it landscape", turned.width > turned.height)
        turned.release()
    }

    @Test fun mirrorFlipsTheImage() {
        val out = export(Project(clips = listOf(clip("patches.mp4").copy(flipHorizontal = true))))
        val frame = out.frame(1_000)
        assertTrue("black band now on the left", frame.mean(0.05f, 0.2f, 0.28f, 0.8f).luma() < 20)
        assertTrue("skin band now on the right", frame.mean(0.72f, 0.2f, 0.95f, 0.8f).luma() > 100)
        out.release()
    }

    /* ------------------------------------- Filters ------------------------------------- */

    @Test fun everyFilterChangesColoursTheWayItShould() {
        val base = clip("patches.mp4")
        val results = Filters.presets.associate { preset ->
            val out = export(Project(clips = listOf(base.copy(filter = preset.id))), shortSide = 240)
            val frame = out.frame(1_000)
            out.release()
            preset.id to frame
        }
        TestMedia.save(contactSheet(Filters.presets.map { it.name to results.getValue(it.id) }), "filters-contact-sheet")

        fun skin(id: String) = results.getValue(id).mean(0.05f, 0.2f, 0.28f, 0.8f)
        fun sky(id: String) = results.getValue(id).mean(0.38f, 0.2f, 0.62f, 0.8f)
        fun black(id: String) = results.getValue(id).mean(0.72f, 0.2f, 0.95f, 0.8f)
        val report = Filters.presets.joinToString("\n") { "${it.name}: skin ${skin(it.id).fmt()} sky ${sky(it.id).fmt()} black ${black(it.id).fmt()}" }
        File(TestMedia.outputDir, "filters.txt").writeText(report)

        // No filter = the original colours (skin D99E80, sky 598CE6).
        assertTrue(report, abs(skin("none")[0] - 217) < 14 && abs(sky("none")[2] - 230) < 14 && black("none").luma() < 16)
        for (p in Filters.presets.filter { it.id != Filters.NONE }) {
            val diff = listOf(::skin, ::sky, ::black).maxOf { f -> (0..2).maxOf { abs(f(p.id)[it] - f("none")[it]) } }
            assertTrue("${p.name} should visibly change the picture\n$report", diff > 6)
        }
        for (id in listOf("bw", "noir")) assertTrue("$id removes colour\n$report", sky(id).saturation() < 12 && skin(id).saturation() < 12)
        for (id in listOf("vivid", "pop", "drama")) assertTrue("$id boosts colour\n$report", sky(id).saturation() > sky("none").saturation() + 5)
        val warmth = { id: String -> sky(id)[0] - sky(id)[2] }
        for (id in listOf("warm", "golden")) assertTrue("$id warms\n$report", warmth(id) > warmth("none") + 8)
        for (id in listOf("warm", "golden", "cool")) assertTrue("$id keeps black black\n$report", black(id).luma() < 6)
        assertTrue("cool cools\n$report", warmth("cool") < warmth("none") - 8)
        assertTrue("sepia browns the sky\n$report", sky("sepia")[0] > sky("sepia")[2])
        for (id in listOf("fade", "vintage", "film", "dreamy")) assertTrue("$id lifts blacks\n$report", black(id).luma() > black("none").luma() + 6)
    }

    @Test fun adjustmentsWork() {
        val base = clip("patches.mp4")
        fun sky(a: Adjustments) = export(Project(clips = listOf(base.copy(adjust = a))), 240).let { o -> o.frame(1_000).mean(0.38f, 0.2f, 0.62f, 0.8f).also { o.release() } }
        val original = sky(Adjustments())
        assertTrue("brighter", sky(Adjustments(brightness = 0.6f)).luma() > original.luma() + 10)
        assertTrue("darker", sky(Adjustments(brightness = -0.6f)).luma() < original.luma() - 10)
        assertTrue("grey", sky(Adjustments(saturation = -1f)).saturation() < 12)
    }

    /* ------------------------------------- Canvas ------------------------------------- */

    @Test fun canvasShapesAndBackgrounds() {
        val landscape = clip("landscape.mp4")
        fun frame(canvas: Canvas) = export(Project(clips = listOf(landscape), canvas = canvas)).let { o ->
            assertTrue("9:16 output ${o.width}×${o.height}", abs(o.width * 16 - o.height * 9) < 40)
            o.frame(1_000).also { o.release() }
        }
        val black = frame(Canvas(Aspect.PORTRAIT_9_16, Background.BLACK))
        val blur = frame(Canvas(Aspect.PORTRAIT_9_16, Background.BLUR))
        val fill = frame(Canvas(Aspect.PORTRAIT_9_16, fill = true))
        TestMedia.save(contactSheet(listOf("Black bars" to black, "Blurred" to blur, "Fill" to fill), 3), "canvas")
        assertTrue("black bars", black.mean(0.1f, 0.02f, 0.9f, 0.15f).luma() < 12)
        assertTrue("blurred background is not black", blur.mean(0.1f, 0.02f, 0.9f, 0.15f).luma() > 25)
        assertTrue("fill has no bars", fill.mean(0.1f, 0.02f, 0.9f, 0.15f).luma() > 25)
    }

    /* ------------------------------------- Layers ------------------------------------- */

    @Test fun textAppearsWhereItShould() {
        val text = TextLayer(
            startUs = 0, endUs = 2_000_000, text = "HELLO", effect = TextEffect.BOX,
            color = Color.WHITE, accentColor = Color.RED, transform = Transform(x = 0.5f, y = 0.5f, width = 0.8f),
        )
        val out = export(Project(clips = listOf(clip("blue-portrait.mp4")), textLayers = listOf(text)))
        val frame = out.frame(1_000)
        TestMedia.save(frame, "text-box")
        val box = frame.mean(0.15f, 0.47f, 0.85f, 0.53f)
        val background = frame.mean(0.1f, 0.05f, 0.9f, 0.2f)
        assertTrue("red box with white text ${box.fmt()}", box[0] > 150 && box[2] < 170)
        assertTrue("blue background ${background.fmt()}", background[2] > 150 && background[0] < 60)
        out.release()
    }

    @Test fun keyframesMoveAStickerAcrossTheScreen() {
        val yellow = TestMedia.solidPng("yellow", Color.YELLOW)
        val sticker = StickerLayer(
            startUs = 0, endUs = 2_000_000, imageUri = yellow.toString(),
            keyframes = listOf(Keyframe(0, Transform(x = 0.2f, y = 0.5f, width = 0.2f)), Keyframe(1_600_000, Transform(x = 0.8f, y = 0.5f, width = 0.2f))),
        )
        val out = export(Project(clips = listOf(clip("blue-portrait.mp4")), stickerLayers = listOf(sticker)))
        fun yellowCentreX(timeMs: Long): Float {
            val f = out.frame(timeMs)
            var sum = 0f; var n = 0
            for (y in 0 until f.height step 4) for (x in 0 until f.width step 4) {
                val c = f.getPixel(x, y)
                if (Color.red(c) > 180 && Color.green(c) > 180 && Color.blue(c) < 110) { sum += x; n++ }
            }
            assertTrue("sticker visible at $timeMs ms", n > 10)
            return sum / n / f.width
        }
        val start = yellowCentreX(100)
        val end = yellowCentreX(1_800)
        TestMedia.save(contactSheet(listOf("0.1 s" to out.frame(100), "1.8 s" to out.frame(1_800)), 2), "keyframes")
        assertTrue("starts left ($start)", start < 0.35f)
        assertTrue("ends right ($end)", end > 0.65f)
        out.release()
    }

    @Test fun greenScreenMakesGreenSeeThrough() {
        fun frame(key: ChromaKey?, startUs: Long = 0): OutputVideo {
            val overlay = OverlayVideo(
                startUs = startUs, uri = TestMedia.uri("greenscreen.mp4").toString(), sourceDurationUs = 2_000_000,
                width = 640, height = 640, hasAudio = false, transform = Transform(width = 1f), chromaKey = key,
            )
            return export(ProjectEdits.addOverlayVideo(Project(clips = listOf(clip("blue-portrait.mp4"))), overlay))
        }
        val keyed = frame(ChromaKey())
        val plain = frame(null)
        val k = keyed.frame(1_000)
        val p = plain.frame(1_000)
        TestMedia.save(contactSheet(listOf("Green screen on" to k, "Off" to p), 2), "green-screen")
        val keyedEdge = k.mean(0.04f, 0.45f, 0.2f, 0.55f)
        val plainEdge = p.mean(0.04f, 0.45f, 0.2f, 0.55f)
        assertTrue("green removed, blue shows through ${keyedEdge.fmt()}", keyedEdge[2] > 150 && keyedEdge[1] < 120)
        assertTrue("without key the green stays ${plainEdge.fmt()}", plainEdge[1] > 150 && plainEdge[2] < 120)
        val centre = k.mean(0.42f, 0.47f, 0.58f, 0.53f)
        assertTrue("red subject kept ${centre.fmt()}", centre[0] > 150 && centre[1] < 100)
        keyed.release(); plain.release()

        // An overlay that starts later is hidden before it starts.
        val late = frame(null, startUs = 1_000_000)
        assertTrue("not yet visible", late.frame(500).mean(0.04f, 0.45f, 0.2f, 0.55f)[1] < 100)
        assertTrue("visible later", late.frame(1_500).mean(0.04f, 0.45f, 0.2f, 0.55f)[1] > 150)
        assertNear(2_000, late.durationMs, 150, "duration unchanged by overlay")
        late.release()
    }

    /* ------------------------------------- Transitions ------------------------------------- */

    @Test fun fadeDarkensTheCut() {
        val c = clip("patches.mp4")
        val p = Project(clips = listOf(c, c.copy(id = "second", transitionIn = Transition.FADE_BLACK)))
        val out = export(p)
        val atCut = out.frame(2_000).mean(0.05f, 0.2f, 0.28f, 0.8f).luma()
        val middle = out.frame(1_000).mean(0.05f, 0.2f, 0.28f, 0.8f).luma()
        assertTrue("cut $atCut vs middle $middle", atCut < middle * 0.4f)
        out.release()
    }

    @Test fun everyTransitionExports() {
        val c = ProjectEdits.trimClip(clip("landscape.mp4"), 0, 1_000_000)
        val clips = Transition.entries.mapIndexed { i, t -> c.copy(id = "c$i", transitionIn = if (i == 0) Transition.NONE else t) }
        val out = export(Project(clips = clips))
        assertNear(Transition.entries.size * 1_000L, out.durationMs, 250, "duration")
        TestMedia.save(contactSheet(Transition.entries.drop(1).mapIndexed { i, t -> t.label to out.frame((i + 1) * 1_000L + 150) }, 4), "transitions")
        out.release()
    }

    /* ------------------------------------- Audio ------------------------------------- */

    @Test fun musicIsMixedAndCutToTheVideo() {
        var p = Project(clips = listOf(clip("patches.mp4").copy(volume = 0.5f)))
        val music = MediaImport.audio(TestMedia.context, TestMedia.uri("music.m4a"), AudioKind.MUSIC, 0)!!
        p = ProjectEdits.addAudio(p, music.copy(fadeInUs = 500_000, fadeOutUs = 500_000, volume = 0.8f))
        assertEquals("music is cut to the video", p.durationUs, p.audioTracks.single().durationUs)
        val out = export(p)
        assertTrue(out.hasAudio)
        assertNear(p.durationUs / 1000, out.durationMs, 150, "duration")
        out.release()
    }

    @Test fun silentClipsStillExport() {
        val out = export(Project(clips = listOf(clip("sixty-fps.mp4"), clip("photo.jpg"))))
        assertNear(5_000, out.durationMs, 200, "duration")
        out.release()
    }

    /* ------------------------------------- GIF ------------------------------------- */

    @Test fun thumbnailsLoadForEveryKindOfClip() = runBlocking {
        val thumbs = com.adlha.app.engine.Thumbnails(TestMedia.context)
        val names = listOf("real-h264-1072x1920.mp4", "real-hevc-oneplus.mp4", "landscape.mp4", "rotated-phone.mp4", "sixty-fps.mp4", "very-short.mp4")
        for (name in names) for (size in listOf(120, 240)) {
            val clip = TestMedia.clip(name)
            val bitmap = thumbs.frame(clip.uri, clip.kind, clip.trimStartUs, size)
            assertNotNull("thumbnail for $name at $size", bitmap)
            assertTrue("$name thumbnail fits $size (${bitmap!!.width}x${bitmap.height})", maxOf(bitmap.width, bitmap.height) <= size + 2)
            if (size == 240) TestMedia.save(bitmap, "thumb-$name.png")
        }
        thumbs.release()
    }

    @Test fun gifExport() {
        val result = runBlocking { exporter.exportGif(Project(clips = listOf(clip("patches.mp4"))), GifExportSettings(320, 10)) {} }
        val bytes = result.file.readBytes()
        assertEquals("GIF89a", String(bytes, 0, 6))
        val width = (bytes[6].toInt() and 255) or ((bytes[7].toInt() and 255) shl 8)
        val height = (bytes[8].toInt() and 255) or ((bytes[9].toInt() and 255) shl 8)
        assertEquals(568, width)
        assertEquals(320, height)
        val frames = bytes.indices.count { i -> i + 1 < bytes.size && bytes[i] == 0x21.toByte() && bytes[i + 1] == 0xF9.toByte() }
        assertTrue("about 20 frames, got $frames", frames in 17..23)
        result.file.copyTo(File(TestMedia.outputDir, "export.gif"), overwrite = true)
    }
}
