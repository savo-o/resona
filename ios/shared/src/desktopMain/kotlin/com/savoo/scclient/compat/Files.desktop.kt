package com.savoo.scclient.compat

actual fun fileLastModified(path: String): Long = java.io.File(path).lastModified()
