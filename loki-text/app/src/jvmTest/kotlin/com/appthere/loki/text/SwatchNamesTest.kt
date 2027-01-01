package com.appthere.loki.text

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test

/**
 * The colour swatches in the ribbon's menus (#219): each says its colour's name and its role, and where a colour stays
 * chosen (borders), whether it is the chosen one.
 */
@OptIn(ExperimentalTestApi::class)
class SwatchNamesTest {
    private val env = RibbonEnv(emptyMap(), CommandState.EMPTY, FormatState.EMPTY, emptyList(), emptyMap(), onRun = {}, onRunWith = { _, _ -> })

    private fun SemanticsNodeInteraction.assertRole(role: Role) = assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, role))

    /** Shows [content], opens the menu behind the button named [button], and checks that choosing a colour is said. */
    private fun ComposeUiTest.choosingIsSaid(button: String, content: @Composable () -> Unit) {
        setContent { MaterialTheme { content() } }
        onAllNodes((hasText(button) or hasContentDescription(button)) and hasClickAction()).onFirst().performClick()
        onNodeWithContentDescription("Red").assertRole(Role.RadioButton).performClick()
        onNodeWithContentDescription("Red").assertIsSelected()
        onNodeWithContentDescription("Navy").assertRole(Role.RadioButton).assertIsNotSelected()
    }

    @Test fun tableBorders() = runComposeUiTest { choosingIsSaid("Borders") { TableExtras("Table Design", "Borders", env) } }

    @Test fun paragraphBorders() = runComposeUiTest { choosingIsSaid("Borders") { HomeGroup("Paragraph", env) } }

    @Test fun pictureBorder() = runComposeUiTest { choosingIsSaid("Picture Border") { PictureGroup("Picture Styles", env) } }

    /** A colour menu that applies the colour at once is a set of buttons, each named for its colour. */
    @Test fun shadingColours() = runComposeUiTest {
        setContent { MaterialTheme { HomeGroup("Paragraph", env) } }
        onAllNodes(hasContentDescription("Shading options") and hasClickAction()).onFirst().performClick()
        onNodeWithContentDescription("Light Yellow").assertRole(Role.Button)
    }
}
