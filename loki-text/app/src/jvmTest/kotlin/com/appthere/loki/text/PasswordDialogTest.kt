package com.appthere.loki.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a person, or a screen reader, gets from the dialog that asks for a document's password. */
@OptIn(ExperimentalTestApi::class)
class PasswordDialogTest {
    private val field = hasSetTextAction()
    private val wrongText = "That password isn't right"

    /** The dialog for [ask], with what it was given to open and the number of times it was cancelled. */
    private fun shown(ask: PasswordAsk, test: ComposeUiTest.(opened: List<String>, cancelled: () -> Int) -> Unit) = runComposeUiTest {
        val opened = mutableListOf<String>()
        var cancelled = 0
        setContent { PasswordDialog(ask, onOpen = { opened += it }, onCancel = { cancelled++ }) }
        test(opened) { cancelled }
    }

    @Test fun itNamesTheFileAndTakesThePasswordAsAPasswordField() = shown(PasswordAsk("/docs/Quarterly plan.docx")) { _, _ ->
        onNodeWithText("Quarterly plan.docx is protected", substring = true).assertIsDisplayed()
        onNode(field).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        // Nothing is wrong yet, so nothing says so, and there is nothing to open with.
        onNodeWithText(wrongText, substring = true).assertDoesNotExist()
        onNodeWithText("Open").assertIsNotEnabled()
    }

    @Test fun whatIsTypedIsWhatOpensIt() = shown(PasswordAsk("/docs/a.docx")) { opened, cancelled ->
        onNode(field).performTextInput("open sesame")
        onNodeWithText("Open").assertIsEnabled().performClick()
        assertEquals(listOf("open sesame"), opened)
        assertEquals(0, cancelled())
    }

    @Test fun enterOpensItToo() = shown(PasswordAsk("/docs/a.docx")) { opened, _ ->
        onNode(field).performTextInput("open sesame")
        onNode(field).performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("open sesame"), opened)
    }

    @Test fun cancelGivesUpWithoutAPassword() = shown(PasswordAsk("/docs/a.docx")) { opened, cancelled ->
        onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled())
        assertEquals(emptyList(), opened)
    }

    /** The app's way: the refusal of the first try is a new ask, for the same file, that says the password was wrong. */
    @Test fun aWrongPasswordIsSaidAndTheFieldStartsEmptyForTheNextTry() = runComposeUiTest {
        val tries = mutableListOf<String>()
        setContent {
            var ask by remember { mutableStateOf(PasswordAsk("/docs/a.docx")) }
            PasswordDialog(ask, onOpen = { tries += it; ask = PasswordAsk("/docs/a.docx", wrong = true) }, onCancel = {})
        }
        onNode(field).performTextInput("open sesame!")
        onNodeWithText("Open").performClick()
        assertEquals(listOf("open sesame!"), tries)
        onNodeWithText(wrongText, substring = true).assertIsDisplayed()
        // The wrong one is gone, so it isn't opened again by a stray Enter or click; the next try is typed anew.
        onNodeWithText("Open").assertIsNotEnabled()
        onNode(field).performTextInput("open sesame")
        onNodeWithText("Open").assertIsEnabled().performClick()
        assertEquals(listOf("open sesame!", "open sesame"), tries)
    }
}
