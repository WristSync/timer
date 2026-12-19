package com.dev.wristsynctimer.ui.theme

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val storageKey: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun isDark(systemInDarkTheme: Boolean): Boolean = when (this) {
        SYSTEM -> systemInDarkTheme
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStorageKey(key: String?): ThemeMode =
            entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

interface ThemePreferences {
    val themeMode: StateFlow<ThemeMode>
    fun setThemeMode(mode: ThemeMode)
}

class SharedPreferencesThemePreferences(
    private val sharedPreferences: SharedPreferences,
) : ThemePreferences {
    private val _themeMode = MutableStateFlow(readStoredMode())
    override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    override fun setThemeMode(mode: ThemeMode) {
        sharedPreferences.edit { putString(KEY_THEME_MODE, mode.storageKey) }
        _themeMode.value = mode
    }

    private fun readStoredMode(): ThemeMode =
        ThemeMode.fromStorageKey(sharedPreferences.getString(KEY_THEME_MODE, null))

    companion object {
        const val PREFS_NAME = "wristsync_ui_prefs"
        const val KEY_THEME_MODE = "theme_mode"
    }
}
