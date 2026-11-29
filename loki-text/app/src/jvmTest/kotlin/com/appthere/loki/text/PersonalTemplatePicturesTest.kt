package com.appthere.loki.text

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.runComposeUiTest
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@OptIn(ExperimentalTestApi::class)
class PersonalTemplatePicturesTest {
    /** Saves a built-in template as the personal template [file]. */
    private fun save(file: File, builtin: String) {
        Engine().use { engine ->
            engine.execute("file.new", buildJsonObject { put("template", builtin) })
            engine.execute("file.saveTemplate", buildJsonObject { put("path", file.absolutePath) })
        }
    }

    private fun listed(dir: File): List<TemplateChoice.File> = Engine().use { engine ->
        parsePersonalTemplates(engine.execute("file.listTemplates", buildJsonObject { put("dir", dir.absolutePath) }))
    }

    private fun pictures(templates: List<TemplateChoice.File>) = runBlocking { PersonalTemplatePictures.load(templates) }

    private fun ImageBitmap.pixels(): List<Int> = toPixelMap().buffer.toList()

    private fun inFolder(test: (File) -> Unit) {
        val dir = Files.createTempDirectory("loki-templates").toFile()
        try { test(dir) } finally { dir.deleteRecursively() }
    }

    @Test fun eachReadableTemplateHasAPictureOfItsOwnFirstPage() = inFolder { dir ->
        save(File(dir, "a-letter.dotx"), "letter")
        File(dir, "b-broken.dotx").writeText("not a template")
        save(File(dir, "c-report.dotx"), "report")
        val templates = listed(dir)
        val drawn = pictures(templates)
        assertEquals(listOf("a-letter.dotx", "c-report.dotx"), drawn.keys.map { File(it).name }.sorted())
        val (letter, report) = drawn.entries.sortedBy { it.key }.map { it.value.pixels() }
        assertFalse(letter == report, "two different templates were drawn alike")
    }

    @Test fun theGalleryShowsAPersonalTemplatesPictureOnItsCard() = inFolder { dir ->
        save(File(dir, "mine.dotx"), "letter")
        File(dir, "broken.dotx").writeText("not a template")
        val templates = listed(dir)
        runComposeUiTest {
            setContent { TemplateGallery(templates, onChoose = {}, onBrowse = {}) }
            fun shown(name: String) =
                onAllNodesWithTag(templatePictureTag(templates.single { File(it.path).name == name }.path), useUnmergedTree = true)
                    .fetchSemanticsNodes().size
            waitUntil(timeoutMillis = 60_000) { shown("mine.dotx") == 1 }
            assertEquals(0, shown("broken.dotx"))
        }
    }

    @Test fun aTemplateThatChangedIsDrawnAgain() = inFolder { dir ->
        val file = File(dir, "mine.dotx")
        save(file, "letter")
        file.setLastModified(1_000_000_000_000)
        val first = listed(dir)
        val before = pictures(first).getValue(first.single().path).pixels()
        save(file, "report")
        file.setLastModified(1_100_000_000_000)
        val second = listed(dir)
        assertFalse(before == pictures(second).getValue(second.single().path).pixels(), "the old picture was kept")
    }
}
