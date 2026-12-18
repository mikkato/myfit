package ru.myfit.aichat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import ru.myfit.inference.ChatMessage

/**
 * Кэш состояния экрана чата (поправка владельца 18.12): лента, поле ввода и
 * «занятость» живут вне композиции ChatScreen (холдер держит MainScreen) —
 * при уходе на другой таб и возврате состояние восстанавливается. Смена
 * движка (vmKey) сбрасывает кэш (урок донора P-4). Процесс-death не
 * переживает — цель ровно одна: безусловные табы без потери ввода.
 */
class ChatScreenCache {
    private var vmKey: String? = null
    var items: SnapshotStateList<ChatItem> = mutableStateListOf()
        private set
    var history: SnapshotStateList<ChatMessage> = mutableStateListOf()
        private set
    var input: String by mutableStateOf("")
    var busy: Boolean by mutableStateOf(false)

    /** Сброс при смене движка; вызывается ChatScreen при каждой композиции. */
    fun ensure(newKey: String) {
        if (vmKey != newKey) {
            vmKey = newKey
            items = mutableStateListOf()
            history = mutableStateListOf()
            input = ""
            busy = false
        }
    }
}

/** Делегат `var x by …` поверх поля кэша (локальные var с аксессорами в Kotlin нельзя). */
class BackedState<T>(private val get: () -> T, private val set: (T) -> Unit) {
    operator fun getValue(nothing: Any?, property: kotlin.reflect.KProperty<*>): T = get()
    operator fun setValue(nothing: Any?, property: kotlin.reflect.KProperty<*>, value: T) = set(value)
}
