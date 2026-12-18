package com.appthere.loki.kit

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Settings kept in a file, on the desktop and Android. [file] is asked each time, and may answer null while there is
 * nowhere to keep them yet (on Android, before the app has a folder): then nothing is read and a save is forgotten.
 */
class FileSettingsStore(private val file: () -> File?) : SettingsStore {
    override fun load(): String? = runCatching { file()?.takeIf { it.isFile }?.readText() }.getOrNull()

    override fun save(text: String) {
        runCatching {
            val f = file() ?: return
            f.parentFile?.mkdirs()
            // Write beside it and rename, so a crash mid-write leaves the old file whole.
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
