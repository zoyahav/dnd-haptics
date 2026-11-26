package com.local.dndhaptics

import android.content.ContentResolver
import android.provider.Settings

interface SettingsStore {
    fun getGlobalInt(key: String, default: Int): Int
    fun getSystemInt(key: String, default: Int): Int
    fun getSecureInt(key: String, default: Int): Int
    fun putSystemInt(key: String, value: Int): Result<Unit>
    fun putSecureInt(key: String, value: Int): Result<Unit>
}

class AndroidSettingsStore(
    private val contentResolver: ContentResolver
) : SettingsStore {

    override fun getGlobalInt(key: String, default: Int): Int {
        return Settings.Global.getInt(contentResolver, key, default)
    }

    override fun getSystemInt(key: String, default: Int): Int {
        return Settings.System.getInt(contentResolver, key, default)
    }

    override fun getSecureInt(key: String, default: Int): Int {
        return Settings.Secure.getInt(contentResolver, key, default)
    }

    override fun putSystemInt(key: String, value: Int): Result<Unit> {
        return runCatching {
            val ok = Settings.System.putInt(contentResolver, key, value)
            if (!ok) {
                throw IllegalStateException("Settings.System.putInt returned false for $key")
            }
        }
    }

    override fun putSecureInt(key: String, value: Int): Result<Unit> {
        return runCatching {
            val ok = Settings.Secure.putInt(contentResolver, key, value)
            if (!ok) {
                throw IllegalStateException("Settings.Secure.putInt returned false for $key")
            }
        }
    }
}
