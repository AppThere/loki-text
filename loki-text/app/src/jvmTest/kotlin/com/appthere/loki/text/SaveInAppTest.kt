package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/** Saving as the app's own screens drive it, with the user's files stood in for. */
@OptIn(ExperimentalTestApi::class)
class SaveInAppTest {
    private fun document() = File.createTempFile("loki-inapp-", ".docx").apply {
        delete(); deleteOnExit()
        Engine().use { it.execute("file.saveAs", buildJsonObject { put("path", path) }) }
    }

    private class Files : UsersFiles {
        /** What each copy to the user's file answers, in turn; the last stands for the rest. */
        var answers = ArrayDeque<String?>()
        var hold: CountDownLatch? = null
        var unsent = false
        @Volatile var copies = 0
        val discarded = mutableListOf<String>()
        override fun prepare(path: String): (() -> Unit) = {}
        override fun publish(path: String): String? {
            copies++
            hold?.await(30, TimeUnit.SECONDS)
            return if (answers.size > 1) answers.removeFirst() else answers.firstOrNull()
        }
        override fun isUnsent(path: String) = unsent
        override fun discard(path: String) { discarded += path }
        override fun currentCopy(path: String): String = path
    }

    private fun ComposeUiTest.shows(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.waitForText(text: String) = waitUntil(text, 40_000) { shows(text) }

    private fun ComposeUiTest.chooseSave() {
        onNodeWithContentDescription("Menu").performClick()
        waitForIdle()
        onAllNodes(hasText("Save") and hasClickAction()).onFirst().performScrollTo().performClick()
    }

    private class Window(val files: Files, val path: String) {
        var closeRequests by mutableStateOf(0)
        var closed = false
    }

    private fun ComposeUiTest.open(window: Window, restored: Boolean = false) = setContent {
        CompositionLocalProvider(LocalUsersFiles provides window.files) {
            Box(Modifier.size(1200.dp, 800.dp)) {
                App(closeRequest = window.closeRequests, onClose = { window.closed = true }, initialPath = window.path, restoredWindow = restored)
            }
        }
    }

    @Test fun whileASaveIsOnItsWayTheWindowStays() = runComposeUiTest {
        val files = Files().apply { hold = CountDownLatch(1) }
        val window = Window(files, document().path)
        open(window)
        waitForText("Page 1 of 1")
        chooseSave()
        waitUntil("the copy to start", 20_000) { files.copies == 1 }
        waitForText("Saving…")
        window.closeRequests++
        waitForText("Wait for the save to finish")
        assertEquals(false, window.closed)
        files.hold!!.countDown()
        waitUntil("saved", 20_000) { !shows("Wait for the save to finish") && !shows("Saving…") }
        waitForIdle()
        window.closeRequests++
        waitUntil("closed, with nothing to ask", 20_000) { window.closed }
    }

    @Test fun afterAFailedSaveClosingAsksAndOnlyASaveOrGivingUpCloses() = runComposeUiTest {
        val files = Files().apply { answers.add("the drive is gone") }
        val window = Window(files, document().path)
        open(window)
        waitForText("Page 1 of 1")
        chooseSave()
        waitForText("the drive is gone")
        onNodeWithText("OK").performClick()
        waitForIdle()
        window.closeRequests++
        waitForText("Save changes?")
        // Saving from the question fails again: the window stays.
        onAllNodes(hasText("Save") and hasClickAction()).onFirst().performClick()
        waitForText("the drive is gone")
        assertEquals(false, window.closed)
        onNodeWithText("OK").performClick()
        waitForIdle()
        window.closeRequests++
        waitForText("Save changes?")
        onNodeWithText("Don't save").performClick()
        waitUntil("closed", 20_000) { window.closed }
        assertEquals(listOf(window.path), files.discarded)
    }

    @Test fun aDocumentThatNeverReachedItsFileSaysSoWhenOpened() = runComposeUiTest {
        open(Window(Files().apply { unsent = true }, document().path))
        waitForText("never reached your file")
    }

    @Test fun aDocumentThatFailsToOpenIsNotCalledAnUnsentVersion() = runComposeUiTest {
        val broken = File.createTempFile("loki-broken-", ".docx").apply { writeText("not a document"); deleteOnExit() }
        open(Window(Files().apply { unsent = true }, broken.path))
        waitUntil("the window", 40_000) { onAllNodesWithContentDescription("Menu").fetchSemanticsNodes().isNotEmpty() }
        repeat(6) { waitForIdle(); Thread.sleep(500) }
        // The status bar says why it failed, in place of the page count: so the open was tried, and did fail.
        assertEquals(false, shows("Page 1 of 1"))
        assertEquals(false, shows("never reached your file"))
    }

    // The app was ended with work only recovery has: a window brought back offers it, over the older saved document.
    @Test fun aRestoredWindowOffersTheRecoveryCopies() = runComposeUiTest {
        val dir = File(profileDir()!!, "recovery").apply { deleteRecursively(); parentFile.mkdirs() }
        Engine().use { ended ->
            ended.call("loki.enableRecovery", buildJsonObject { put("dir", dir.path) })
            ended.insertText("Typed and never saved.")
            // The engine makes the first copy ten seconds after a change.
            val until = System.currentTimeMillis() + 11_000
            while (System.currentTimeMillis() < until) { ended.call("loki.recoveryTick"); Thread.sleep(50) }
        }
        try {
            open(Window(Files(), document().path), restored = true)
            waitForText("Recover unsaved documents")
        } finally {
            dir.deleteRecursively()
        }
    }
}
