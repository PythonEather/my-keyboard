package com.expressive.keyboard

import android.content.SharedPreferences

/**
 * A read-only stand-in for the preferences that answers every question with the default it was asked with and remembers it.
 * Reading the settings through it gives the default value of every setting, key by key, without a second list of defaults to
 * keep in step (used by the "Changed settings" list in Diagnostics).
 */
internal class RecordingPrefs : SharedPreferences {
    val recorded = LinkedHashMap<String, Any>()

    override fun getAll(): MutableMap<String, *> = HashMap<String, Any>()
    override fun getString(key: String, defValue: String?): String? { if (defValue != null) recorded.putIfAbsent(key, defValue); return defValue }
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? { if (defValues != null) recorded.putIfAbsent(key, defValues.toSet()); return defValues }
    override fun getInt(key: String, defValue: Int): Int { recorded.putIfAbsent(key, defValue); return defValue }
    override fun getLong(key: String, defValue: Long): Long { recorded.putIfAbsent(key, defValue); return defValue }
    override fun getFloat(key: String, defValue: Float): Float { recorded.putIfAbsent(key, defValue); return defValue }
    override fun getBoolean(key: String, defValue: Boolean): Boolean { recorded.putIfAbsent(key, defValue); return defValue }
    override fun contains(key: String): Boolean = false
    override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException("read only")
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
}
