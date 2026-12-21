package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The app draws some ribbon groups itself and finds them by the engine's (tab, group) names. A name the engine no
 * longer uses is not an error anywhere: the group just falls back to generic buttons (#134). This asks the engine.
 */
class EngineGroupsTest {
    private val listed: Set<Pair<String, String>> = Engine().use { e -> parseCommands(e.commands()).map { it.tab to it.group }.toSet() }

    @Test fun everyGroupTheAppDrawsItselfIsOneTheEngineLists() {
        // The groups the app adds to a tab have no commands of the engine's there.
        val added = APP_GROUPS.map { it.first to it.second }.toSet()
        val drawn = CUSTOM_GROUPS.flatMap { (tab, groups) -> groups.map { tab to it } }
        assertEquals(emptyList(), drawn.filter { it !in added && it !in listed })
    }

    @Test fun everyGroupGivenExtraControlsIsOneTheEngineLists() {
        assertEquals(emptyList(), (EXTRA_GROUPS + TABLE_EXTRA_GROUPS).filter { it !in listed })
    }
}
