package com.savoo.scclient.compat

import java.io.File as JFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** One .properties file per store. The first character of a value records its type. */
actual class SharedPreferencesImpl private constructor(name: String) : SharedPreferences {
    private val file = JFile(Platform.filesDirPath, "prefs/$name.properties")
    private val values = Properties().apply {
        if (file.exists()) file.reader(Charsets.UTF_8).use { load(it) }
    }

    actual override fun getString(key: String, defValue: String?): String? = read(key, 's') ?: defValue

    actual override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        read(key, 'x')?.let(::decodeSet) ?: defValues

    actual override fun getInt(key: String, defValue: Int): Int = read(key, 'i')?.toIntOrNull() ?: defValue
    actual override fun getLong(key: String, defValue: Long): Long = read(key, 'l')?.toLongOrNull() ?: defValue
    actual override fun getFloat(key: String, defValue: Float): Float = read(key, 'f')?.toFloatOrNull() ?: defValue
    actual override fun getBoolean(key: String, defValue: Boolean): Boolean =
        read(key, 'b')?.toBooleanStrictOrNull() ?: defValue

    actual override fun contains(key: String): Boolean = values.containsKey(key)

    actual override fun getAll(): Map<String, *> = values.stringPropertyNames().associateWith { key ->
        val raw = values.getProperty(key)
        val body = raw.drop(1)
        when (raw.firstOrNull()) {
            'i' -> body.toInt()
            'l' -> body.toLong()
            'f' -> body.toFloat()
            'b' -> body.toBoolean()
            'x' -> decodeSet(body)
            else -> body
        }
    }

    actual override fun edit(): SharedPreferences.Editor = EditorImpl()

    private fun read(key: String, type: Char): String? =
        values.getProperty(key)?.takeIf { it.firstOrNull() == type }?.drop(1)

    private fun decodeSet(body: String): Set<String> =
        if (body.isEmpty()) emptySet() else body.split('\u0000').map { it.drop(1) }.toSet()

    private fun save() {
        file.parentFile.mkdirs()
        val temp = JFile(file.path + ".tmp")
        temp.writer(Charsets.UTF_8).use { values.store(it, null) }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private inner class EditorImpl : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, String?>()
        private var clear = false

        override fun putString(key: String, value: String?) = put(key, value?.let { "s$it" })
        override fun putStringSet(key: String, values: Set<String>?) =
            put(key, values?.let { set -> "x" + set.joinToString("\u0000") { "s$it" } })
        override fun putInt(key: String, value: Int) = put(key, "i$value")
        override fun putLong(key: String, value: Long) = put(key, "l$value")
        override fun putFloat(key: String, value: Float) = put(key, "f$value")
        override fun putBoolean(key: String, value: Boolean) = put(key, "b$value")
        override fun remove(key: String) = put(key, null)
        override fun clear(): SharedPreferences.Editor = apply { clear = true }

        override fun apply() {
            commit()
        }

        override fun commit(): Boolean = synchronized(values) {
            if (clear) values.clear()
            changes.forEach { (key, value) -> if (value == null) values.remove(key) else values.setProperty(key, value) }
            runCatching { save() }.isSuccess
        }

        private fun put(key: String, value: String?): SharedPreferences.Editor = apply { changes[key] = value }
    }

    actual companion object {
        private val cache = java.util.concurrent.ConcurrentHashMap<String, SharedPreferences>()

        actual fun get(name: String): SharedPreferences = cache.getOrPut(name) { SharedPreferencesImpl(name) }
    }
}
