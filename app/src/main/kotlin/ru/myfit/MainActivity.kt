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
        container.themeState.startListening()
        // OAuth-редирект, пришедший холодной строкой (myfit://oauth, SYNC-DESIGN §5.2).
        intent?.dataString?.let { container.offerOAuthRedirect(it) }
        setContent {
            val theme = container.themeState.current
            MyFitTheme(mode = theme.mode, paletteOverride = theme.palette) {
                MainScreen(
                    container = container,
                    openDiaryOnStart = intent?.hasExtra(EXTRA_OPEN_DIARY) == true ||
                        savedInstanceState?.getBoolean(EXTRA_OPEN_DIARY) == true,
                    openWeighInOnStart = intent?.hasExtra(EXTRA_OPEN_WEIGH_IN) == true ||
                        savedInstanceState?.getBoolean(EXTRA_OPEN_WEIGH_IN) == true,
                    onDiaryStartConsumed = { intent?.removeExtra(EXTRA_OPEN_DIARY) },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXTRA_OPEN_DIARY, intent?.hasExtra(EXTRA_OPEN_DIARY) == true)
        outState.putBoolean(EXTRA_OPEN_WEIGH_IN, intent?.hasExtra(EXTRA_OPEN_WEIGH_IN) == true)
    }

    /** Тап по напоминанию (ТЗ §4.15): single-top → Дневник (ReminderNotifier). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // OAuth-редирект живой активности (SYNC-DESIGN §5.2): не recreate — state Compose жив.
        intent.dataString?.let { container?.offerOAuthRedirect(it) }
        if (intent.hasExtra(EXTRA_OPEN_DIARY) || intent.hasExtra(EXTRA_OPEN_WEIGH_IN)) recreate()
    }

    private val container get() = (application as? MyFitApp)?.container

    companion object {
        /** Экстра «открыть Дневник» — цель тапа по уведомлению напоминания. */
        const val EXTRA_OPEN_DIARY = "ru.myfit.extra.OPEN_DIARY"

        /** M4-A: тап уведомления weigh_in — Дневник + диалог «Взвеситься». */
        const val EXTRA_OPEN_WEIGH_IN = "ru.myfit.extra.OPEN_WEIGH_IN"
    }
}
