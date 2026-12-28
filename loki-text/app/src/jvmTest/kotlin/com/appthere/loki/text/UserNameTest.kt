package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import java.io.File
import java.util.zip.ZipFile
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The user name of File › Options, which comments, tracked changes and saved files carry (#222). */
@OptIn(ExperimentalTestApi::class)
class UserNameTest {
    @AfterTest fun forgetTheName() = CurrentUser.set(UserName())

    private val nameField = hasSetTextAction() and hasText("User name")

    private fun ComposeUiTest.awaitWindows(count: Int) {
        waitUntil("the windows", 40_000) { onAllNodesWithContentDescription("Search all commands").fetchSemanticsNodes().size == count }
        // Long enough for each window's start-up, on its engine's own thread.
        repeat(10) { waitForIdle(); Thread.sleep(100) }
    }

    private fun ComposeUiTest.choose(command: String, label: String, window: Int) {
        onAllNodesWithContentDescription("Search all commands")[window].performClick()
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Search commands")).performTextInput(command)
        waitForIdle()
        onAllNodes(hasText(label, substring = true) and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
    }

    private fun ComposeUiTest.openOptions(window: Int) {
        choose("file.options", "Options", window)
        waitUntil("the options", 10_000) { onAllNodes(nameField).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.nameShown() = onNode(nameField).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun ComposeUiTest.close(button: String) {
        onNodeWithText(button).performClick()
        waitUntil("the options to close", 10_000) { onAllNodesWithText("User name").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun aNameSetInOneWindowIsTheOthersAndTheNextRuns() = runComposeUiTest {
        var run by mutableStateOf(0)
        setContent {
            key(run) {
                Column {
                    Box(Modifier.size(1000.dp, 380.dp)) { App() }
                    Box(Modifier.size(1000.dp, 380.dp)) { App() }
                }
            }
        }
        awaitWindows(2)
        openOptions(0)
        assertFalse("WordCraft" in nameShown(), nameShown())
        onNode(nameField).performTextReplacement("Ada Lovelace")
        close("OK")
        openOptions(1)
        assertEquals("Ada Lovelace", nameShown(), "in the other window")
        close("Close")
        run++
        awaitWindows(2)
        openOptions(0)
        assertEquals("Ada Lovelace", nameShown(), "in the next run")
    }

    // A document's protection may go by the user name, so the engine lets no one change it there.
    @Test fun aNameAProtectedDocumentRefusesIsTakenUpByTheNextDocument() = runComposeUiTest {
        val file = File.createTempFile("loki-locked-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            engine.insertText("Look, don't touch")
            engine.execute("review.restrict", buildJsonObject { put("mode", "readOnly") })
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        setContent { Box(Modifier.size(1000.dp, 700.dp)) { App(initialPath = file.path) } }
        awaitWindows(1)
        runOnIdle { CurrentUser.set(UserName("Ada Lovelace")) }
        openOptions(0)
        assertEquals(UserName.NOT_SET, nameShown(), "while the document is protected")
        close("Close")
        choose("file.new", "New", 0)
        repeat(10) { waitForIdle(); Thread.sleep(100) }
        openOptions(0)
        assertEquals("Ada Lovelace", nameShown(), "in the next document")
    }

    // What another person opens: every part of a saved file with a comment and a tracked change.
    @Test fun aSavedFileIsCreditedToTheNameSetOrToTheAppsUser() {
        for ((user, credited) in listOf(UserName() to UserName.NOT_SET, UserName("Ada Lovelace", "AL") to "Ada Lovelace")) {
            val file = File.createTempFile("loki-credited-", ".docx").apply { delete(); deleteOnExit() }
            Engine().use { engine ->
                engine.applyUser(user)
                engine.insertText("Some text")
                engine.execute("review.trackChanges")
                engine.insertText(" more")
                engine.execute("review.newComment", buildJsonObject { put("text", "A remark") })
                engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
            }
            val parts = ZipFile(file).use { zip -> zip.entries().asSequence().associate { it.name to zip.getInputStream(it).readBytes().decodeToString() } }
            for (part in listOf("word/document.xml", "word/comments.xml", "docProps/core.xml")) assertTrue(credited in parts.getValue(part), "$part: ${parts[part]}")
            for ((part, text) in parts) assertFalse("WordCraft User" in text, part)
        }
    }

    // The engine answers with initials it made from the name: kept, they would outlive the name.
    @Test fun onlyWhatThePersonSetIsKept() {
        val answer = buildJsonObject { put("author", "Ada Lovelace"); put("initials", "AL") }
        val named = UserName().after("file.options", buildJsonObject { put("author", " Ada Lovelace ") }, answer)
        assertEquals(UserName("Ada Lovelace"), named)
        assertEquals(named, named.after("file.options", buildJsonObject { put("units", "points") }, answer))
        assertEquals(UserName("Ada Lovelace", "X"), named.after("file.options", buildJsonObject { put("initials", "X") }, answer))
        assertEquals(named, named.after("file.options", buildJsonObject { put("initials", "X") }, null), "refused")
    }
}
