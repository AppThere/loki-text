package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PaneCloseTest {
    /** An open pane is kept for the next start, so one without a Close button would stay for good (#280). */
    @Test fun everyPaneCanBeClosed() = runComposeUiTest {
        var open by mutableStateOf(PaneKind.entries.take(1))
        setContent {
            PaneHost(
                open, revision = 0, state = CommandState(emptyMap(), emptySet()), run = { _, _ -> Result.success(null) }, onUi = {},
                onClose = { open = open - it }, modifier = Modifier.size(320.dp, 600.dp),
            )
        }
        for (pane in PaneKind.entries) {
            open = listOf(pane)
            waitForIdle()
            onNode(hasContentDescription("Close", substring = true)).performClick()
            waitForIdle()
            assertEquals(emptyList(), open, "$pane closes")
        }
    }
}
