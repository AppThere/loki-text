package com.appthere.loki.kit

import java.io.File

/**
 * The desktop folder an app keeps its settings in: `$XDG_CONFIG_HOME/<app>`, else `~/.config/<app>`
 * (`~/Library/Application Support/<app>` on macOS, `%APPDATA%\<app>` on Windows). Not created here.
 */
fun desktopConfigDir(app: String): File {
    val home = System.getProperty("user.home").orEmpty()
    val os = System.getProperty("os.name").orEmpty()
    val base = when {
        os.startsWith("Mac") -> File(home, "Library/Application Support")
        os.startsWith("Windows") -> File(System.getenv("APPDATA") ?: home)
        else -> File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config")
    }
    return File(base, app)
}
