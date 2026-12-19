package com.dev.wristsynctimer.ui.theme

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePreferencesTest {

    @Test
    fun defaultsToSystemWhenUnset() {
        val prefs = FakeSharedPreferences()
        val themePrefs = SharedPreferencesThemePreferences(prefs)
        assertEquals(ThemeMode.SYSTEM, themePrefs.themeMode.value)
    }

    @Test
    fun setThemeModeUpdatesFlowAndPersistsAcrossInstances() {
        val prefs = FakeSharedPreferences()
        val firstInstance = SharedPreferencesThemePreferences(prefs)

        firstInstance.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, firstInstance.themeMode.value)
        assertEquals("light", prefs.getString(SharedPreferencesThemePreferences.KEY_THEME_MODE, null))
        assertEquals(ThemeMode.LIGHT, SharedPreferencesThemePreferences(prefs).themeMode.value)

        firstInstance.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, firstInstance.themeMode.value)
        assertEquals("dark", prefs.getString(SharedPreferencesThemePreferences.KEY_THEME_MODE, null))
        assertEquals(ThemeMode.DARK, SharedPreferencesThemePreferences(prefs).themeMode.value)

        firstInstance.setThemeMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, firstInstance.themeMode.value)
        assertEquals("system", prefs.getString(SharedPreferencesThemePreferences.KEY_THEME_MODE, null))
        assertEquals(ThemeMode.SYSTEM, SharedPreferencesThemePreferences(prefs).themeMode.value)
    }

    @Test
    fun unknownStoredValueFallsBackToSystem() {
        val prefs = FakeSharedPreferences(
            mutableMapOf(SharedPreferencesThemePreferences.KEY_THEME_MODE to "sepia"),
        )
        val themePrefs = SharedPreferencesThemePreferences(prefs)
        assertEquals(ThemeMode.SYSTEM, themePrefs.themeMode.value)
    }

    @Test
    fun isDarkResolvesAllCombinations() {
        assertFalse(ThemeMode.SYSTEM.isDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.SYSTEM.isDark(systemInDarkTheme = true))
        assertFalse(ThemeMode.LIGHT.isDark(systemInDarkTheme = false))
        assertFalse(ThemeMode.LIGHT.isDark(systemInDarkTheme = true))
        assertTrue(ThemeMode.DARK.isDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.DARK.isDark(systemInDarkTheme = true))
    }

    private class FakeSharedPreferences(
        private val data: MutableMap<String, Any?> = mutableMapOf(),
    ) : SharedPreferences {
        private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()

        override fun getString(key: String?, defValue: String?): String? =
            if (key != null && data.containsKey(key)) data[key] as? String else defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            if (key != null && data.containsKey(key)) data[key] as? MutableSet<String> else defValues

        override fun getInt(key: String?, defValue: Int): Int =
            if (key != null && data.containsKey(key)) data[key] as? Int ?: defValue else defValue

        override fun getLong(key: String?, defValue: Long): Long =
            if (key != null && data.containsKey(key)) data[key] as? Long ?: defValue else defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            if (key != null && data.containsKey(key)) data[key] as? Float ?: defValue else defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            if (key != null && data.containsKey(key)) data[key] as? Boolean ?: defValue else defValue

        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = FakeEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) {
            listener?.let(listeners::add)
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) {
            listeners.remove(listener)
        }

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = values?.toMutableSet()
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) removals.add(key)
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                val changedKeys = mutableSetOf<String>()
                if (clearAll) {
                    changedKeys.addAll(data.keys)
                    data.clear()
                }
                for (key in removals) {
                    if (data.remove(key) != null) changedKeys.add(key)
                }
                for ((key, value) in pending) {
                    if (value == null) {
                        if (data.remove(key) != null) changedKeys.add(key)
                    } else {
                        data[key] = value
                        changedKeys.add(key)
                    }
                }
                pending.clear()
                removals.clear()
                clearAll = false
                for (listener in listeners.toList()) {
                    for (key in changedKeys) {
                        listener.onSharedPreferenceChanged(this@FakeSharedPreferences, key)
                    }
                }
            }
        }
    }
}
