package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Untitled windows, as Switch Windows, the title bar and Android's Recents name them. */
@OptIn(ExperimentalTestApi::class)
class UntitledNamesTest {
    /** A window that remembers the title it was last told. */
    private class TitledHost : WindowHost by RestoredDocumentTest.Window() {
        @Volatile var told = ""
        override fun setTitle(title: String) { told = title }
    }

    private val untitled = Regex("""^Document(\d+) — """)

    @Test fun untitledWindowsAreNamedApart() = runComposeUiTest {
        val file = File.createTempFile("loki-named-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { it.execute("file.saveAs", buildJsonObject { put("path", file.path) }) }
        val (first, second, start, named) = List(4) { TitledHost() }
        val fromTemplate = TitledHost()
        setContent {
            Column {
                Box(Modifier.size(1000.dp, 200.dp)) { App(windowHost = first) }
                Box(Modifier.size(1000.dp, 200.dp)) { App(windowHost = second) }
                Box(Modifier.size(1000.dp, 200.dp)) { App(windowHost = start, startScreen = true) }
                Box(Modifier.size(1000.dp, 200.dp)) { App(windowHost = named, initialPath = file.path) }
                Box(Modifier.size(1000.dp, 200.dp)) { App(windowHost = fromTemplate, initialPath = TemplateChoice.Builtin("letter", "Letter").asRequest()) }
            }
        }
        waitUntil("every window's title", 40_000) {
            listOf(first, second, fromTemplate).all { untitled.containsMatchIn(it.told) } && file.nameWithoutExtension in named.told
        }
        waitForIdle()
        assertNotEquals(first.told, second.told, "two new documents are told apart")
        val numbers = listOf(first, second, fromTemplate).map { untitled.find(it.told)!!.groupValues[1].toInt() }
        // Only these three have an untitled document to show: no number goes to another window, unseen.
        assertEquals(numbers.size, numbers.toSet().size, "numbers given twice: $numbers")
        assertEquals(numbers.size - 1, numbers.max() - numbers.min(), "numbers taken in between: $numbers")
        assertTrue(untitled.find(start.told) == null, "a window on the start screen has no document to name: ${start.told}")
        assertTrue(untitled.find(named.told) == null, "a document with a file is named by it: ${named.told}")

        // Leaving the start screen for a new document takes the next number, and only that one.
        onNodeWithText("Blank document").performClick()
        waitUntil("the third window's name", 20_000) { untitled.containsMatchIn(start.told) }
        val third = untitled.find(start.told)!!.groupValues[1].toInt()
        assertEquals(numbers.max() + 1, third, "numbers taken in between")
    }
}
