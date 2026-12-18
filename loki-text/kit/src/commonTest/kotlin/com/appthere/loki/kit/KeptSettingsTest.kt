package com.appthere.loki.kit

import kotlin.test.Test
import kotlin.test.assertEquals

class KeptSettingsTest {
    private class Memory(var text: String? = null) : SettingsStore {
        var saves = 0
        override fun load(): String? = text
        override fun save(text: String) { this.text = text; saves++ }
    }

    @Test fun readOnceThenWrittenWholeOnEachChange() {
        val store = Memory("3")
        val kept = KeptSettings(store, { it?.toIntOrNull() ?: 0 }, { it.toString() })
        assertEquals(3, kept.value)
        store.text = "99"
        assertEquals(3, kept.value, "read once per run")
        kept.update { it + 1 }
        assertEquals(4, kept.value)
        assertEquals("4", store.text)
        kept.update { it }
        assertEquals(1, store.saves, "no change, no write")
    }

    @Test fun nothingKeptGivesTheDefaults() {
        val kept = KeptSettings(SettingsStore.None, { it?.toIntOrNull() ?: 7 }, { it.toString() })
        assertEquals(7, kept.value)
        kept.update { 8 }
        assertEquals(8, kept.value, "this run still has the change")
    }
}
