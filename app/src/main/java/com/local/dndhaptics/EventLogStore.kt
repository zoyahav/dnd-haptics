package com.local.dndhaptics

import android.content.Context
import android.content.SharedPreferences

interface StateStore {
    var isEnabled: Boolean
    var lastAppliedDnd: Boolean?
    var savedHapticIntensity: Int?
    var savedKeyboardIntensity: Int?
    fun appendLog(entry: String)
    fun getLogs(): List<String>
    fun clearLogs()
}

class SharedPrefsStateStore(
    private val prefs: SharedPreferences,
    private val maxEntries: Int = 20
) : StateStore {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    override var isEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    override var lastAppliedDnd: Boolean?
        get() = when (prefs.getInt(KEY_LAST_DND, LAST_DND_UNSET)) {
            LAST_DND_TRUE -> true
            LAST_DND_FALSE -> false
            else -> null
        }
        set(value) {
            val encoded = when (value) {
                true -> LAST_DND_TRUE
                false -> LAST_DND_FALSE
                null -> LAST_DND_UNSET
            }
            prefs.edit().putInt(KEY_LAST_DND, encoded).apply()
        }

    override var savedHapticIntensity: Int?
        get() = readPositiveInt(KEY_SAVED_HAPTIC_INTENSITY)
        set(value) = writePositiveInt(KEY_SAVED_HAPTIC_INTENSITY, value)

    override var savedKeyboardIntensity: Int?
        get() = readPositiveInt(KEY_SAVED_KEYBOARD_INTENSITY)
        set(value) = writePositiveInt(KEY_SAVED_KEYBOARD_INTENSITY, value)

    private fun readPositiveInt(key: String): Int? {
        val value = prefs.getInt(key, INTENSITY_UNSET)
        return if (value > 0) value else null
    }

    private fun writePositiveInt(key: String, value: Int?) {
        val encoded = if (value != null && value > 0) value else INTENSITY_UNSET
        prefs.edit().putInt(key, encoded).apply()
    }

    override fun appendLog(entry: String) {
        val clean = entry.replace("\n", " ").trim()
        val updated = buildList {
            add(clean)
            addAll(getLogs())
        }.take(maxEntries)
        prefs.edit().putString(KEY_LOGS, updated.joinToString("\n")).apply()
    }

    override fun getLogs(): List<String> {
        val raw = prefs.getString(KEY_LOGS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }
    }

    override fun clearLogs() {
        prefs.edit().remove(KEY_LOGS).apply()
    }

    companion object {
        private const val PREFS_NAME = "dnd_haptics_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LAST_DND = "last_applied_dnd"
        private const val KEY_SAVED_HAPTIC_INTENSITY = "saved_haptic_intensity"
        private const val KEY_SAVED_KEYBOARD_INTENSITY = "saved_keyboard_intensity"
        private const val KEY_LOGS = "event_logs"
        private const val LAST_DND_UNSET = -1
        private const val LAST_DND_FALSE = 0
        private const val LAST_DND_TRUE = 1
        private const val INTENSITY_UNSET = -1
    }
}
