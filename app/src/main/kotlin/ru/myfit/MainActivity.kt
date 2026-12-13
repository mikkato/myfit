package ru.myfit

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.myfit.ui.MyFitTheme

/** Single-Activity (заморожено ТЗ §3.2): вся навигация — состояние в Compose. */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as MyFitApp).container
        setContent {
            MyFitTheme {
                MainScreen(
                    container = container,
                    openDiaryOnStart = intent?.hasExtra(EXTRA_OPEN_DIARY) == true ||
                        savedInstanceState?.getBoolean(EXTRA_OPEN_DIARY) == true,
                    onDiaryStartConsumed = { intent?.removeExtra(EXTRA_OPEN_DIARY) },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXTRA_OPEN_DIARY, intent?.hasExtra(EXTRA_OPEN_DIARY) == true)
    }

    /** Тап по напоминанию (ТЗ §4.15): single-top → Дневник (ReminderNotifier). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(EXTRA_OPEN_DIARY)) recreate()
    }

    companion object {
        /** Экстра «открыть Дневник» — цель тапа по уведомлению напоминания. */
        const val EXTRA_OPEN_DIARY = "ru.myfit.extra.OPEN_DIARY"
    }
}
