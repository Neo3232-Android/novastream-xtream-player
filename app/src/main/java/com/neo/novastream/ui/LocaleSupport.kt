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
}
