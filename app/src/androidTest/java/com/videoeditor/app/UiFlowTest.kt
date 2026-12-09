package com.videoeditor.app

import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/**
 * A real user journey through the app: pick two phone videos in the system photo picker, see them
 * merged, play, split + undo, add text, add a filter, export, open the result, go Home and find
 * the draft. Screenshots of every step are saved for review.
 */
@RunWith(AndroidJUnit4::class)
class UiFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context get() = TestMedia.context
    private val inserted = mutableListOf<android.net.Uri>()
    private var shot = 0

    private fun screenshot(name: String) {
        compose.waitForIdle()
        device.takeScreenshot(File(TestMedia.outputDir, "ui-%02d-%s.png".format(++shot, name)))
    }

    private fun tagStartsWith(prefix: String) = SemanticsMatcher("testTag starts with $prefix") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
    }

    private fun nodes(prefix: String): SemanticsNodeInteractionCollection = compose.onAllNodes(tagStartsWith(prefix))

    private fun waitFor(timeoutMs: Long = 20_000, what: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) { condition() }
        } catch (e: Throwable) {
            screenshot("FAILED-waiting-for-$what")
            throw AssertionError("Timed out waiting for $what", e)
        }
    }

    /** Puts the user's two real videos into the phone's gallery, as if recorded on it. */
    @Before fun addVideosToGallery() {
        listOf("real-h264-1072x1920.mp4" to 1765220651000L, "real-hevc-oneplus.mp4" to 1765265639000L).forEach { (name, takenAt) ->
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/UiTest")
                put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
            context.contentResolver.openOutputStream(uri)!!.use { out -> TestMedia.file(name).inputStream().use { it.copyTo(out) } }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            inserted += uri
        }
    }

    @After fun cleanUp() {
        inserted.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
    }

    @Test fun fullJourney() {
        // 1. Home
        compose.onNodeWithTag("home:new").assertExists()
        screenshot("home")

        // 2. New project → the system photo picker → select both videos → Add
        compose.onNodeWithTag("home:new").performClick()
        val picker = Pattern.compile(".*(photopicker|providers\\.media).*")
        assertTrue("photo picker opened", device.wait(Until.hasObject(By.pkg(picker)), 15_000))
        device.waitForIdle()
        screenshot("photo-picker")
        val items = device.wait(Until.findObjects(By.pkg(picker).descContains("ideo")), 10_000)
        assertTrue("picker shows our videos (found ${items?.size})", items != null && items.size >= 2)
        items.take(2).forEach { it.click(); device.waitForIdle() }
        val add = device.wait(Until.findObject(By.pkg(picker).textStartsWith("Add")), 5_000)
            ?: device.findObject(By.pkg(picker).textContains("Done"))
        assertTrue("picker has an Add button", add != null)
        add.click()

        // 3. Editor with both clips merged, in recording order
        waitFor(60_000, "two clips on the timeline") { nodes("clip:").fetchSemanticsNodes().size == 2 }
        val total = compose.onNodeWithTag("editor:time").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertTrue("total length shown ($total)", total.contains("/ 0:24."))
        screenshot("editor-two-clips")

        // 4. Play for a moment: the time moves.
        compose.onNodeWithTag("editor:play").performClick()
        Thread.sleep(2_500)
        compose.onNodeWithTag("editor:play").performClick()
        val after = compose.onNodeWithTag("editor:time").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertTrue("playback advanced ($after)", !after.startsWith("0:00.0"))
        screenshot("after-playing")

        // 5. Select a clip, split it, undo.
        nodes("clip:")[0].performClick()
        compose.onNodeWithTag("tool:Split").performClick()
        waitFor(what = "split into three clips") { nodes("clip:").fetchSemanticsNodes().size == 3 }
        screenshot("after-split")
        compose.onNodeWithTag("editor:undo").performClick()
        waitFor(what = "undo back to two clips") { nodes("clip:").fetchSemanticsNodes().size == 2 }

        // 6. Add text.
        compose.onNodeWithTag("tool:Close").performClick()
        compose.onNodeWithTag("tool:Text").performClick()
        compose.onNodeWithTag("text:input").performTextReplacement("Hello from the test")
        compose.onNodeWithTag("panel:done").performClick()
        waitFor(what = "text layer on the timeline") { nodes("layer:").fetchSemanticsNodes().isNotEmpty() }
        screenshot("text-added")

        // 7. Filter on the clip under the playhead.
        compose.onNodeWithTag("tool:Close").performClick()
        compose.onNodeWithTag("tool:Filters").performClick()
        compose.onNodeWithTag("filter:vivid").performClick()
        screenshot("filter-vivid")
        compose.onNodeWithTag("panel:done").performClick()

        // 8. Export at 720p, wait for the result.
        compose.onNodeWithTag("editor:export").performClick()
        compose.onNodeWithTag("chip:720p").performClick()
        screenshot("export-options")
        compose.onNodeWithTag("export:start").performClick()
        waitFor(600_000, "export to finish") { compose.onAllNodesWithTag("export:done").fetchSemanticsNodes().isNotEmpty() }
        screenshot("export-done")

        // The file really is in the Gallery album.
        context.contentResolver.query(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DURATION),
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("%Video Editor%"),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC",
        )!!.use { c ->
            assertTrue("saved video found in Gallery", c.moveToFirst())
            assertTrue("saved video has content", c.getLong(0) > 100_000)
        }

        // 9. Open shows it in another app; back returns to us.
        compose.onNodeWithTag("export:open").performClick()
        device.waitForIdle()
        Thread.sleep(2_000)
        val viewer = device.currentPackageName
        screenshot("opened-in-viewer")
        assertNotEquals("Open launched a viewer app", context.packageName, viewer)
        device.pressBack()
        assertTrue("back in the app", device.wait(Until.hasObject(By.pkg(context.packageName)), 10_000))
        compose.onNodeWithTag("export:close").performClick()

        // 10. Home, where the project is listed as a draft.
        compose.onNodeWithTag("editor:home").performClick()
        waitFor(what = "draft on Home") { nodes("draft:").fetchSemanticsNodes().isNotEmpty() }
        screenshot("home-with-draft")
        assertEquals(1, nodes("draft:").fetchSemanticsNodes().size)
    }
}
