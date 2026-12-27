package com.appthere.loki.text

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a screen reader gets from the table controls the app draws itself (#128): a name, a role and a state each. */
@OptIn(ExperimentalTestApi::class)
class TableControlNamesTest {
    private val ran = mutableListOf<Pair<String, JsonObject>>()

    private fun env(state: String) = RibbonEnv(
        emptyMap(), parseCommandState(Json.parseToJsonElement(state)), FormatState.EMPTY, emptyList(), emptyMap(),
        onRun = {}, onRunWith = { id, params -> ran += id to params },
    )

    private fun ComposeUiTest.styleOptions(state: String) = setContent { MaterialTheme { TableGroup("Table Style Options", env(state)) } }
    private fun ComposeUiTest.alignment(state: String) = setContent { MaterialTheme { TableLayoutGroup("Alignment", emptyList(), env(state)) } }

    private fun SemanticsNodeInteraction.assertRole(role: Role) = assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, role))

    @Test fun aTableStyleOptionIsACheckboxThatSaysWhetherItIsOn() = runComposeUiTest {
        styleOptions("""{"disabled":{},"on":[],"table":{"look":{"headerRow":true,"bandedRows":false},"styles":[]}}""")
        onNodeWithText("Header Row").assertRole(Role.Checkbox).assertIsOn()
        onNodeWithText("Banded Rows").assertRole(Role.Checkbox).assertIsOff().performClick()
        onNodeWithText("Header Row").performClick()
        assertEquals(listOf("""{"bandedRows":true}""", """{"headerRow":false}"""), ran.map { it.second.toString() })
    }

    @Test fun aCellAlignmentHasANameAndSaysWhetherItIsTheCurrentOne() = runComposeUiTest {
        alignment("""{"disabled":{},"on":[],"table":{"look":{},"cellAlign":"bottomRight","styles":[]}}""")
        onNodeWithContentDescription("Align Bottom Right").assertRole(Role.RadioButton).assertIsSelected()
        onNodeWithContentDescription("Align Top Left").assertRole(Role.RadioButton).assertIsNotSelected().performClick()
        assertEquals(listOf("""{"value":"topLeft"}"""), ran.map { it.second.toString() })
    }

    @Test fun bothSayWhenTheyCannotBeUsed() = runComposeUiTest {
        val reason = "The caret is not in a table"
        val state = """{"disabled":{"table.look":"$reason","table.cellAlign":"$reason"},"on":[],"table":null}"""
        setContent {
            MaterialTheme {
                Column {
                    TableGroup("Table Style Options", env(state))
                    TableLayoutGroup("Alignment", emptyList(), env(state))
                }
            }
        }
        onNodeWithText("Header Row").assertRole(Role.Checkbox).assertIsNotEnabled()
        onNodeWithContentDescription("Align Center").assertRole(Role.RadioButton).assertIsNotEnabled()
    }
}
