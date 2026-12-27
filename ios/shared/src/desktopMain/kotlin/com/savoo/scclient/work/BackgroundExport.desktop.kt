package com.savoo.scclient.work

/** Nothing runs while the app is closed; AutoExportManager.catchUpIfDue() at startup covers it. */
actual object BackgroundExport {
    actual fun schedule(intervalHours: Long) = Unit
    actual fun cancel() = Unit
}
