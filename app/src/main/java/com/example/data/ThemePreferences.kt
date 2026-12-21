package com.example.data

import android.content.Context

/**
 * Persistencia local ligera de la preferencia de tema Claro / Oscuro.
 */
class ThemePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDarkTheme(defaultDark: Boolean = false): Boolean {
        return prefs.getBoolean(KEY_DARK_THEME, defaultDark)
    }

    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "notaflow_ui_prefs"
        private const val KEY_DARK_THEME = "dark_theme_enabled"
    }
}
