package com.savoo.scclient.compat

import java.text.DateFormat
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

actual object DateFormatting {
    actual fun pattern(epochMs: Long, pattern: String, localeTag: String, timeZoneId: String): String =
        SimpleDateFormat(pattern, java.util.Locale.forLanguageTag(localeTag))
            .apply { timeZone = TimeZone.getTimeZone(timeZoneId) }
            .format(Date(epochMs))

    // Styles arrive as NSDateFormatterStyle values: 0 none, 1 short .. 4 full.
    actual fun localized(epochMs: Long, dateStyle: Int, timeStyle: Int, localeTag: String, timeZoneId: String): String {
        val locale = java.util.Locale.forLanguageTag(localeTag)
        fun style(value: Int) = when (value) {
            1 -> DateFormat.SHORT
            2 -> DateFormat.MEDIUM
            3 -> DateFormat.LONG
            else -> DateFormat.FULL
        }
        val format = when {
            dateStyle == 0 && timeStyle == 0 -> return ""
            dateStyle == 0 -> DateFormat.getTimeInstance(style(timeStyle), locale)
            timeStyle == 0 -> DateFormat.getDateInstance(style(dateStyle), locale)
            else -> DateFormat.getDateTimeInstance(style(dateStyle), style(timeStyle), locale)
        }
        format.timeZone = TimeZone.getTimeZone(timeZoneId)
        return format.format(Date(epochMs))
    }

    actual fun integer(value: Long, localeTag: String): String =
        NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag(localeTag)).format(value)

    actual fun sleep(ms: Long) = java.lang.Thread.sleep(ms)

    actual fun nanoTime(): Long = java.lang.System.nanoTime()
}
