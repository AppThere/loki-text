package com.appthere.loki.kit

import java.awt.FileDialog
import java.awt.Frame
import java.io.File

actual fun usersFiles(config: FilesConfig): UsersFiles = DesktopFiles

/** The desktop's files: the system's file dialog gives a real path, so the engine writes the person's file itself. */
object DesktopFiles : UsersFiles {
    override fun pick(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? {
        val dialog = FileDialog(null as Frame?, if (save) kt("Save As") else kt("Open"), if (save) FileDialog.SAVE else FileDialog.LOAD)
        if (save && suggestedName.isNotBlank()) dialog.file = suggestedName
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return File(dialog.directory ?: "", name).path
    }

    override fun available(r: RecentDocument): Boolean = File(r.path).isFile

    override fun reopen(r: RecentDocument): String? = r.path.takeIf { File(it).isFile }
}
