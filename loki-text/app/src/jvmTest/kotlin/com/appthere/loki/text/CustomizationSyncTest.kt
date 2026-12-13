package com.appthere.loki.text

import com.appthere.loki.kit.parseCommands
import com.appthere.loki.kit.RibbonLayout
import com.appthere.loki.kit.assignParams
import com.appthere.loki.kit.builtInKeys
import com.appthere.loki.kit.parseKeyCustom
import com.appthere.loki.kit.parseRibbonLayout
import com.appthere.loki.kit.removeParams
import com.appthere.loki.kit.applyCustomization
import com.appthere.loki.kit.toJson
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

/** Two windows are two engines: what one is told to be, from the settings the other saved. */
class CustomizationSyncTest {
    private fun Engine.layout() = parseRibbonLayout(execute("tools.customizeRibbon"))!!
    private fun Engine.keys() = parseKeyCustom(execute("tools.customizeKeyboard"))
    private fun Engine.ribbon(params: String) = execute("tools.customizeRibbon", kotlinx.serialization.json.Json.parseToJsonElement(params) as JsonObject)

    /** What a window saves after a change in [engine], whose settings were [fresh] before any. */
    private fun saved(engine: Engine, fresh: RibbonLayout) = Settings(
        ribbon = engine.layout().takeIf { it != fresh }?.toJson(),
        keys = engine.keys().takeIf { it.commands.isNotEmpty() }?.toJson(),
    )

    private fun twoWindows(check: (a: Engine, b: Engine, sync: () -> Unit) -> Unit) = Engine().use { a ->
        Engine().use { b ->
            val fresh = a.layout()
            val builtIn = builtInKeys(parseCommands(a.commands()))
            check(a, b) { saved(a, fresh).let { b.applyCustomization(it.ribbon, it.keys, builtIn) } }
        }
    }

    @Test fun aChangeReachesTheOtherEngine() = twoWindows { a, b, sync ->
        a.ribbon("""{"hide":"Draw"}""")
        a.ribbon("""{"qatAdd":"format.bold"}""")
        a.execute("tools.customizeKeyboard", assignParams("format.italic", "Alt+F1"))
        sync()
        assertEquals(a.layout(), b.layout())
        assertEquals(a.keys(), b.keys())
    }

    @Test fun anUndoneChangeIsUndoneInTheOtherEngineToo() = twoWindows { a, b, sync ->
        val untouched = b.layout()
        a.ribbon("""{"hide":"Draw"}""")
        a.execute("tools.customizeKeyboard", removeParams("format.bold", "Mod+B"))
        a.execute("tools.customizeKeyboard", assignParams("format.italic", "Alt+F1"))
        sync()
        a.ribbon("""{"reset":true}""")
        a.execute("tools.customizeKeyboard", buildJsonObject { put("reset", true) })
        sync()
        assertEquals(untouched, b.layout())
        assertEquals(emptyList(), b.keys().commands)
    }
}
