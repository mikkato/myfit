package ru.myfit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.myfit.data.SettingsKv
import ru.myfit.model.MyFitPalette
import ru.myfit.model.ThemeCatalog
import ru.myfit.model.ThemeMode

/**
 * Стор выбора оформления (правка 13.12: ручные темы Omarchy + режим light/dark/
 * amoled). Источник правды — SettingsKv (ключи `theme_mode`, `theme_id`);
 * подписка через [SettingsKv.listen] даёт живое переключение без рестарта.
 * Значения — иммутабельные пары, читаются из Composition (stable-класс).
 */
class AppThemeState(private val settings: SettingsKv) {

    /** Разрешённая пара: режим (null = системный) + палитра темы (null = классика). */
    data class Current(val mode: ThemeMode?, val palette: MyFitPalette?, val themeId: String?)

    var current by mutableStateOf(read())
        private set

    /** Подписка на живое изменение (вызывается один раз из :app). */
    fun startListening() {
        settings.listen { key ->
            if (key == KEY_MODE || key == KEY_ID) current = read()
        }
    }

    fun setThemeId(id: String?) {
        settings.putString(KEY_ID, id)
        current = read()
    }

    fun setMode(mode: ThemeMode?) {
        if (mode == null) settings.remove(KEY_MODE) else settings.putString(KEY_MODE, mode.key)
        current = read()
    }

    /** Подпись текущей темы для «О программе» (режим + имя темы, если выбрана). */
    fun label(): String {
        val modeLabel = when (current.mode) {
            ThemeMode.LIGHT -> "Светлая"
            ThemeMode.DARK -> "Тёмная"
            ThemeMode.AMOLED -> "AMOLED"
            null -> "Системная"
        }
        val spec = ThemeCatalog.byId(current.themeId)
        return if (spec != null) "$modeLabel · ${spec.name}" else modeLabel
    }

    private fun read(): Current {
        val mode = settings.getString(KEY_MODE, null)?.let { raw ->
            ThemeMode.entries.firstOrNull { it.key == raw }
        }
        val id = settings.getString(KEY_ID, null)
        return Current(mode, ThemeCatalog.resolve(id), id)
    }

    companion object {
        const val KEY_MODE = "theme_mode"
        const val KEY_ID = "theme_id"
        private val ThemeMode.key: String
            get() = name.lowercase()
    }
}
