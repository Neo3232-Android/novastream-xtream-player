package com.neo.novastream.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** Per-app language on every supported Android version. */
object LocaleSupport {
    fun apply(code: String) {
        val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val wanted = code.trim()
        if (current == wanted) return
        AppCompatDelegate.setApplicationLocales(
            if (wanted.isBlank()) LocaleListCompat.getEmptyLocaleList()
            else LocaleListCompat.forLanguageTags(wanted)
        )
    }
    fun isArabic(code: String, systemLanguage: String): Boolean =
        (code.ifBlank { systemLanguage }).startsWith("ar", ignoreCase = true)

    /** Locale for dates/numbers in the chosen app language. */
    fun locale(code: String, systemLanguage: String): java.util.Locale =
        if (isArabic(code, systemLanguage)) {
            java.util.Locale.forLanguageTag("ar-EG")
        } else {
            java.util.Locale.getDefault()
        }

    /** True when the chosen app language lays out right-to-left. */
    fun isRtl(code: String, systemLanguage: String): Boolean =
        isArabic(code, systemLanguage)

    fun formatDate(code: String, epochMs: Long): String =
        java.text.SimpleDateFormat(
            "d MMM yyyy",
            locale(code, java.util.Locale.getDefault().language),
        ).format(java.util.Date(epochMs))

    fun formatNumber(code: String, value: Long): String =
        java.text.NumberFormat.getIntegerInstance(
            locale(code, java.util.Locale.getDefault().language),
        ).format(value)
}
