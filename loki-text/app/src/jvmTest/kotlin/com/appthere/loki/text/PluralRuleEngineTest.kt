package com.appthere.loki.text

import com.appthere.loki.kit.PluralTable
import com.appthere.loki.kit.plural
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.pluralRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PluralRuleEngineTest {
    // The rule as it comes from the real engine words a row with Russian's three forms.
    @Test fun theEnginesRuleChoosesARowsForm() {
        val rows = mapOf("{n} file|{n} files" to listOf("one", "few", "many"))
        Engine().use { engine ->
            val ru = engine.pluralRule("ru")
            assertEquals(listOf("one", "few", "many", "one"), listOf(1L, 2L, 5L, 101L).map { plural(PluralTable(rows, ru), it, "{n} file", "{n} files") })
            assertNull(engine.pluralRule("xx"))
        }
    }
}
