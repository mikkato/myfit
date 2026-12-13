package ru.myfit.data

import android.content.Context
import android.content.SharedPreferences

/**
 * KV-настройки поверх SharedPreferences `mf_settings` (ТЗ §4: настройки — SP,
 * НЕ БД; секретов здесь нет — они в [SecretCipher]).
 */
class SettingsKv(context: Context, name: String = PREFS_NAME) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun getString(key: String, default: String?): String? =
        prefs.getString(key, default)

    fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    fun getBool(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)

    fun putBool(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun contains(key: String): Boolean = prefs.contains(key)

    /**
     * Подписка на изменения (правка 13.12, темы): подписчик живёт столько же,
     * сколько держит ссылку вызывающий (Compose-стор в :app — процесс Activity;
     * утечки нет, слушатель один на приложение).
     */
    fun listen(onChange: (key: String) -> Unit): () -> Unit {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            key?.let(onChange)
        }
        prefs.registerOnSharedPreferenceChangeListener(l)
        return { prefs.unregisterOnSharedPreferenceChangeListener(l) }
    }

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun keys(): Set<String> = prefs.all.keys

    companion object {
        const val PREFS_NAME = "mf_settings"
    }
}
