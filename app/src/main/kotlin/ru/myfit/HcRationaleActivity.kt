package ru.myfit

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/**
 * Rationale-экран Health Connect (спецификация connect-client 1.1.0, Android ≤13:
 * permission-controller показывает это Activity перед диалогом разрешений).
 * Только текст; на Android 14+ система игнорирует декларацию. Русская строка —
 * доктрина ошибок/текстов UI myfit.
 */
class HcRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                text = "myfit запрашивает доступ к шагам и весу в Health Connect: " +
                    "шаги читаются для дневника, вес записывается копией после ручного взвешивания. " +
                    "Данные не покидают устройство."
                setPadding(48, 96, 48, 48)
                textSize = 16f
            },
        )
    }
}
