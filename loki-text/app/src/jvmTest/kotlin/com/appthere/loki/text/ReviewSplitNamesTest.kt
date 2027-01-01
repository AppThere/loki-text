package com.appthere.loki.text

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test

/**
 * Review's split buttons on the full ribbon show their names, as the other buttons of their size do (#235), and a
 * screen reader still hears the whole name, starting with the one shown.
 */
@OptIn(ExperimentalTestApi::class)
class ReviewSplitNamesTest {
    private val env = RibbonEnv(emptyMap(), CommandState.EMPTY, FormatState.EMPTY, emptyList(), emptyMap(), onRun = {}, onRunWith = { _, _ -> })

    @Test fun acceptRejectAndDeleteShowTheirNames() = runComposeUiTest {
        setContent { Row { ReviewGroup("Comments", env, emptyList()); ReviewGroup("Changes", env, emptyList()) } }
        for (shown in listOf("Delete", "Accept", "Reject")) onNode(hasText(shown), useUnmergedTree = true).assertIsDisplayed()
        // The shorter caption is drawn, the button's name is the command's.
        for (name in listOf("Accept and Move to Next", "Reject and Move to Next")) {
            onNode(hasContentDescription(name) and hasText(name.substringBefore(" "))).assertIsDisplayed()
        }
    }
}
