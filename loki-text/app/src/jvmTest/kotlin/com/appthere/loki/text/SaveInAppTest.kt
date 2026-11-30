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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import kotlin.test.assertTrue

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
        override fun publish(path: String, document: Boolean): String? {
            copies++
            hold?.await(30, TimeUnit.SECONDS)
            return if (answers.size > 1) answers.removeFirst() else answers.firstOrNull()
        }
        override fun isUnsent(path: String) = unsent
        override fun discard(path: String) { discarded += path }
        /** Fetching the document for a restored window: held until counted down, and unreachable if [gone]. */
        var fetching: CountDownLatch? = null
        var gone = false
        override fun currentCopy(path: String): String? {
            fetching?.await(30, TimeUnit.SECONDS)
            return path.takeIf { !gone }
        }
        override fun destination(path: String) = path
        /** What the picker answers, in turn; and the names it was given to suggest. */
        val picks = ArrayDeque<String>()
        val suggested = mutableListOf<String>()
        override fun pick(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? {
            suggested += suggestedName
            return picks.removeFirstOrNull()
        }
    }

    private fun ComposeUiTest.shows(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.waitForText(text: String) = waitUntil(text, 40_000) { shows(text) }

    private fun ComposeUiTest.chooseSave() {
        onNodeWithContentDescription("Menu").performClick()
        waitForIdle()
        onAllNodes(hasText("Save") and hasClickAction()).onFirst().performScrollTo().performClick()
    }

    private class Window(val files: Files, val path: String, val host: WindowHost? = null) {
        var closeRequests by mutableStateOf(0)
        var closed = false
    }

    private fun ComposeUiTest.open(window: Window, restored: Boolean = false) = setContent {
        CompositionLocalProvider(LocalUsersFiles provides window.files) {
            Box(Modifier.size(1200.dp, 800.dp)) {
                App(
                    closeRequest = window.closeRequests, onClose = { window.closed = true }, initialPath = window.path,
                    windowHost = window.host, restoredWindow = restored,
                )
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

    private fun ComposeUiTest.hasMenu() = onAllNodesWithContentDescription("Menu").fetchSemanticsNodes().isNotEmpty()

    // A page to type on while the document is on its way would take text that its arrival then hides.
    @Test fun nothingCanBeTypedWhileARestoredWindowFetchesItsDocument() = runComposeUiTest {
        val files = Files().apply { fetching = CountDownLatch(1) }
        open(Window(files, document().path), restored = true)
        waitForText("Opening your document…")
        assertEquals(false, hasMenu())
        assertEquals(false, shows("Page 1 of 1"))
        files.fetching!!.countDown()
        waitForText("Page 1 of 1")
        assertEquals(false, shows("Opening your document…"))
    }

    @Test fun aFetchThatHangsCanBeLeftBehind() = runComposeUiTest {
        val files = Files().apply { fetching = CountDownLatch(1) }
        val host = RestoredDocumentTest.Window()
        val window = Window(files, document().path, host)
        try {
            open(window, restored = true)
            waitForText("Opening your document…")
            onNodeWithText("Stop waiting").performClick()
            waitForText("couldn't be read")
            waitUntil("the app", 20_000) { hasMenu() }
            waitForIdle()
            assertEquals(window.path, host.told.lastOrNull(), "it is tried again next time")
        } finally {
            files.fetching!!.countDown()
        }
    }

    // Offline, say: ended again, the window must still know which document it is to fetch.
    @Test fun aWindowThatCantReadItsDocumentKeepsWhichOneItHad() = runComposeUiTest {
        val host = RestoredDocumentTest.Window()
        val window = Window(Files().apply { gone = true }, document().path, host)
        open(window, restored = true)
        waitForText("couldn't be read")
        waitUntil("told", 20_000) { host.told.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf<String?>(window.path), host.told.distinct())
    }

    // A restored copy opens beside the document there is, which the window then no longer shows or asks about.
    @Test fun restoringOverUnsavedWorkAsksFirst() = runComposeUiTest {
        withARecoveryCopy {
            open(Window(Files().apply { unsent = true }, document().path), restored = true)
            // What the window has to say first; then the offer.
            waitForText("never reached your file")
            onNodeWithText("OK").performClick()
            waitForText("Recover unsaved documents")
            onNodeWithText("Restore").performClick()
            waitForText("Save changes?")
        }
    }

    @Test fun restoringACopyOpensItAsUnsaved() = runComposeUiTest {
        withARecoveryCopy {
            val window = Window(Files(), document().path)
            open(window, restored = true)
            waitForText("Recover unsaved documents")
            onNodeWithText("Restore").performClick()
            waitForText("4 words")
            onNodeWithText("Close").performClick()
            waitForIdle()
            window.closeRequests++
            waitForText("Save changes?")
        }
    }

    /** A window that remembers what it was told about closing. */
    private class ClosingHost : WindowHost by RestoredDocumentTest.Window() {
        val asks = mutableListOf<Boolean>()
        override fun setCloseAsks(asks: Boolean) { this.asks += asks }
    }

    // Android passes Back on to the app only while closing would ask; the rest of the time Back is the system's.
    @Test fun theWindowIsToldWhenClosingWouldAsk() = runComposeUiTest {
        val host = ClosingHost()
        val files = Files().apply { answers.addAll(listOf("the drive is gone", null)) }
        open(Window(files, document().path, host))
        waitForText("Page 1 of 1")
        waitUntil("told it wouldn't ask", 10_000) { host.asks.lastOrNull() == false }
        chooseSave()
        waitForText("the drive is gone")
        onNodeWithText("OK").performClick()
        waitUntil("told it would ask", 10_000) { host.asks.lastOrNull() == true }
        chooseSave()
        waitUntil("told it wouldn't ask, once saved", 20_000) { host.asks.lastOrNull() == false && !shows("Saving…") }
    }

    // A copy in a format that keeps less is not taken for a change made on the way: the question says what happened, and
    // offers a format that keeps everything.
    @Test fun closingAfterSavingAsPlainTextOffersAWordDocument() = runComposeUiTest {
        withARecoveryCopy {
            fun place(extension: String) = File.createTempFile("loki-inapp-", extension).apply { delete(); deleteOnExit() }.path
            val files = Files().apply { picks.addAll(listOf(place(".txt"), place(".docx"))) }
            val window = Window(files, document().path)
            open(window, restored = true)
            waitForText("Recover unsaved documents")
            onNodeWithText("Restore").performClick()
            waitForText("4 words")
            onNodeWithText("Close").performClick()
            waitForIdle()
            window.closeRequests++
            waitForText("Save changes?")
            onAllNodes(hasText("Save") and hasClickAction()).onFirst().performClick()
            waitForText("Save as Word Document")
            assertEquals(false, window.closed)
            onNodeWithText("Save as Word Document").performClick()
            waitUntil("closed", 20_000) { window.closed }
            assertTrue(files.suggested.last().endsWith(".docx"), "${files.suggested}")
        }
    }

    // The offer of recovery copies must not cover the reason the document isn't there.
    @Test fun whyADocumentCouldntBeOpenedIsReadBeforeRecoveryIsOffered() = runComposeUiTest {
        withARecoveryCopy {
            open(Window(Files().apply { gone = true }, document().path), restored = true)
            waitForText("couldn't be read")
            // The copies are found on recovery's own schedule: given time to arrive.
            repeat(10) { waitForIdle(); Thread.sleep(500) }
            assertEquals(false, shows("Recover unsaved documents"))
            onNodeWithText("OK").performClick()
            waitForText("Recover unsaved documents")
        }
    }

    // Said where it is read: the status bar is behind the dialog.
    @Test fun duringASaveTheRecoveryDialogSaysWhyItCantRestore() = runComposeUiTest {
        withARecoveryCopy {
            val files = Files().apply { hold = CountDownLatch(1) }
            try {
                open(Window(files, document().path))
                waitForText("Page 1 of 1")
                chooseSave()
                waitUntil("the copy to start", 20_000) { files.copies == 1 }
                onNodeWithContentDescription("Menu").performClick()
                waitForIdle()
                onNodeWithText("Recover Unsaved Documents…").performScrollTo().performClick()
                waitForText("Restore opens a copy")
                waitForText("Wait for the save to finish")
                onNodeWithText("Restore").assertIsNotEnabled()
                files.hold!!.countDown()
                waitUntil("the save to end", 20_000) { !shows("Wait for the save to finish") }
                onNodeWithText("Restore").assertIsEnabled()
            } finally {
                files.hold!!.countDown()
            }
        }
    }

    /** A recovery copy left by a run that ended, where the app looks for them, while [check] runs. */
    private fun withARecoveryCopy(check: () -> Unit) {
        val dir = File(profileDir()!!, "recovery").apply { deleteRecursively(); parentFile.mkdirs() }
        Engine().use { ended ->
            ended.call("loki.enableRecovery", buildJsonObject { put("dir", dir.path) })
            ended.insertText("Typed and never saved.")
            // The engine makes the first copy ten seconds after a change.
            val until = System.currentTimeMillis() + 11_000
            while (System.currentTimeMillis() < until) { ended.call("loki.recoveryTick"); Thread.sleep(50) }
        }
        try {
            check()
        } finally {
            dir.deleteRecursively()
        }
    }

    // The app was ended with work only recovery has: a window brought back offers it, over the older saved document.
    @Test fun aRestoredWindowOffersTheRecoveryCopies() = runComposeUiTest {
        withARecoveryCopy {
            open(Window(Files(), document().path), restored = true)
            waitForText("Recover unsaved documents")
        }
    }
}
