package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bullets made with Define New Bullet join the Bullets menu (#286). */
@OptIn(ExperimentalTestApi::class)
class BulletLibraryTest {
    @Test fun aBulletIsKeptOnceNewestFirstUpToALimit() {
        assertEquals(listOf("★", "†"), emptyList<String>().withBullet("★").withBullet("†").withBullet("★"))
        assertEquals(listOf("★"), listOf("★").withBullet(BULLET_GLYPHS.first()), "a built-in bullet is there already")
        val many = ('a'..'z').fold(emptyList<String>()) { l, c -> l.withBullet(c.toString()) }
        assertEquals(MAX_OWN_BULLETS, many.size)
        assertEquals("z", many.first())
    }

    @Test fun theBulletsAreThereAtTheNextLaunch() {
        val s = Settings(bullets = listOf("😀", "★"))
        assertEquals(s, Settings.parse(s.toJson()))
        assertEquals(listOf("★"), Settings.parse("""{"bullets":["★","","ab",5,null,"\u0007","★","•"]}""").bullets, "what is no bullet is dropped")
        assertEquals(emptyList(), Settings.parse("""{"bullets":"★"}""").bullets)
    }

    // Below the first level too, where `para.bullets` would give the level's usual bullet.
    @Test fun choosingOneGivesTheCaretsLevelThatBullet() = Engine().use { engine ->
        engine.insertText("An item")
        engine.execute("para.bullets")
        engine.execute("para.listLevel", buildJsonObject { put("level", 1) })
        val choice = bulletChoices(listOf("★"), null).first { it.label == "★" }
        engine.execute(choice.command, choice.params)
        val levels = (engine.execute("list.get") as JsonObject)["levels"]!!.jsonArray
        assertEquals("★", levels[1].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun aBulletMadeInTheDialogIsInTheMenu() = runComposeUiTest {
        setContent { Box(Modifier.size(1400.dp, 800.dp)) { App() } }
        press("the Bullets menu button", hasContentDescription("Bullets options"))
        press("Define New Bullet", hasText("Define New Bullet…", substring = true))
        // The dialog starts with ★, which the library does not have built in.
        press("OK", hasText("OK"))
        press("the Bullets menu button", hasContentDescription("Bullets options"))
        // A row of the menu is set in from its edge, unlike the dialog's own ★.
        waitUntil("★ in the menu", 20_000) { onAllNodes(hasText("    ★") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("★" in Settings.parse(settingsStore.load()).bullets, "and in the settings file")
    }

    private fun ComposeUiTest.press(what: String, which: SemanticsMatcher) {
        waitUntil(what, 40_000) { onAllNodes(which and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(which and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
}
