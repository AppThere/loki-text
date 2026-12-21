package com.appthere.loki.text

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test

/** The two groups an engine rename had left without their menus (#134): each is drawn under its new name, and opens. */
@OptIn(ExperimentalTestApi::class)
class RenamedGroupsTest {
    private val env = RibbonEnv(emptyMap(), CommandState.EMPTY, FormatState.EMPTY, emptyList(), emptyMap(), onRun = {}, onRunWith = { _, _ -> })

    private fun ComposeUiTest.named(name: String) = onAllNodes(hasText(name, substring = true) or hasContentDescription(name, substring = true), useUnmergedTree = true).onFirst()

    @Test fun decorativeTextHasItsStyleGallery() = runComposeUiTest {
        setContent { CustomGroup("Shape Format", "Decorative Text Styles", env) }
        named("Decorative Text Styles").assertIsDisplayed().performClick()
        named(WORDART_STYLES.first().first).assertIsDisplayed()
    }

    @Test fun aDiagramHasItsColorMenu() = runComposeUiTest {
        setContent { GroupExtras("SmartArt Design", "Diagram Styles", env) }
        named("Change Colors").assertIsDisplayed().performClick()
        named(SMART_ART_COLORS.first().first).assertIsDisplayed()
    }
}
