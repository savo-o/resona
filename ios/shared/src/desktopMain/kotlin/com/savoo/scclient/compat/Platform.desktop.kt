package com.savoo.scclient.compat

import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File as JFile
import java.net.URI

actual object Platform {
    private val appData: String = java.lang.System.getenv("APPDATA") ?: java.lang.System.getProperty("user.home")
    private val localAppData: String = java.lang.System.getenv("LOCALAPPDATA") ?: appData

    actual val filesDirPath: String by lazy { dir("$appData/Resona") }
    actual val documentsDirPath: String by lazy { dir(java.lang.System.getProperty("user.home") + "/Documents/Resona") }
    actual val cacheDirPath: String by lazy { dir("$localAppData/Resona/cache") }

    actual val bundleId: String get() = "com.savoo.resona"
    actual val buildNumber: Int get() = 1
    actual val versionName: String get() = "2.1"
    actual val isDebug: Boolean get() = java.lang.Boolean.getBoolean("resona.debug")
    actual val languageTag: String get() = systemLanguageTag
    actual val deviceModel: String get() = "Windows PC"
    actual val osVersion: String
        get() = java.lang.System.getProperty("os.name") + " " + java.lang.System.getProperty("os.version")

    private val systemLanguageTag: String = java.util.Locale.getDefault().toLanguageTag()

    actual fun openUrl(url: String): Boolean = runCatching { Desktop.getDesktop().browse(URI(url)) }.isSuccess

    actual fun share(text: String) = copyToClipboard(text)

    actual fun shareFile(path: String, mimeType: String) = FilePickers.exportFile(path)

    actual fun copyToClipboard(text: String) {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }

    actual fun showToast(text: String, long: Boolean) = ToastHost.show(text, long)

    actual fun setWebCookie(url: String, cookie: String) = CookieManager.getInstance().setCookie(url, cookie)

    actual fun clearWebData() = CookieManager.getInstance().removeAllCookies(null)

    actual fun applyLanguage(tag: String?) {
        val resolved = tag ?: systemLanguageTag
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag(resolved))
        Locale.setDefault(Locale.forLanguageTag(resolved))
    }

    private fun dir(path: String): String = JFile(path).apply { mkdirs() }.absoluteFile.invariantSeparatorsPath
}
