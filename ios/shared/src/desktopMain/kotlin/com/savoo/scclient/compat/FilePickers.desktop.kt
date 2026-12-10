package com.savoo.scclient.compat

import java.awt.FileDialog
import java.awt.Frame
import java.io.File as JFile
import javax.swing.SwingUtilities

actual object FilePickers {
    actual fun createDocument(fileName: String, mimeType: String, onResult: (Uri?) -> Unit) = onUi {
        onResult(choose(FileDialog.SAVE, fileName.ifBlank { "export" })?.let(::toUri))
    }

    actual fun openDocument(mimeTypes: List<String>, onResult: (Uri?) -> Unit) = onUi {
        onResult(choose(FileDialog.LOAD, null)?.let(::toUri))
    }

    actual fun pickImage(onResult: (Uri?) -> Unit) = onUi {
        onResult(choose(FileDialog.LOAD, "*.jpg;*.jpeg;*.png;*.webp")?.let(::toUri))
    }

    actual fun exportFiles(paths: List<String>, onResult: (Boolean) -> Unit) = onUi {
        val ok = paths.map { export(it) }.all { it }
        onResult(ok)
    }

    actual fun exportFile(path: String) = onUi { export(path) }

    private fun export(path: String): Boolean {
        val source = JFile(path)
        val target = choose(FileDialog.SAVE, source.name) ?: return false
        return runCatching { source.copyTo(target, overwrite = true) }.isSuccess
    }

    private fun choose(mode: Int, suggested: String?): JFile? {
        val dialog = FileDialog(null as Frame?, "Resona", mode)
        if (suggested != null) dialog.file = suggested
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return JFile(dialog.directory, name)
    }

    private fun toUri(file: JFile): Uri =
        Uri.parse("file://" + file.absolutePath.replace('\\', '/').replace("%", "%25").replace("+", "%2B"))

    private fun onUi(block: () -> Unit) = SwingUtilities.invokeLater(block)
}
