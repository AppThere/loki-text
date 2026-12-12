package com.appthere.loki.text

import com.appthere.loki.kit.KeytipDropdownMenu
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A menu is a popup, which the window's key handler never hears, so a plain `DropdownMenu` gets no keytips and
 * nothing else shows it. The app's menus use [KeytipDropdownMenu].
 */
class MenuKeytipGuardTest {
    /** Files that may call `DropdownMenu` itself: the wrapper, and a dialog (dialogs have no keytips). */
    private val allowed = setOf("Keytips.kt", "ListsDialog.kt")

    // The call alone: not KeytipDropdownMenu, nor a mention in a comment, which has no parenthesis.
    private val plainMenu = Regex("""\bDropdownMenu\(""")

    @Test fun theAppsMenusTakeKeytips() {
        // Gradle runs the tests in the module's folder.
        val sources = File("src").listFiles().orEmpty().filter { it.name.endsWith("Main") }
            .flatMap { dir -> dir.walk().filter { it.extension == "kt" }.toList() }
        val callers = sources.filter { plainMenu.containsMatchIn(it.readText()) }
        // The wrapper calls it, so finding no caller at all would mean nothing was searched.
        assertTrue(callers.any { it.name == "Keytips.kt" }, "no sources found under ${File("src").absolutePath}")
        assertEquals(emptyList(), callers.filter { it.name !in allowed }.map { it.path }, "use KeytipDropdownMenu in these")
    }
}
