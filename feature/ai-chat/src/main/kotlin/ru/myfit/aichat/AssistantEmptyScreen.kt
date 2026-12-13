package ru.myfit.aichat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfIcons
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import androidx.compose.ui.graphics.Color

/**
 * Таб «Ассистент» (UI-DOC §3.4, TD §9.2/FD-9): сам чат — M5; сейчас только
 * empty state при ненастроенном LLM: герой-иконка, «Ассистент не настроен»,
 * body «Добавьте эндпоинт в Настройках — любой OpenAI-совместимый» (текст
 * ТЗ/UI-DOC: «Настройте эндпоинт в Настройках»), кнопка «Открыть настройки»
 * (btnLargeVisual/Hit 48/56) → таб Настройки. Таб не скрывается (FD-9).
 */
@Composable
fun AssistantEmptyScreen(
    endpointConfigured: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
            modifier = Modifier.padding(MfSpace.s4),
        ) {
            Icon(
                MfIcons.Assistant,
                contentDescription = null,
                tint = Color(palette.onSurfaceVariant),
                modifier = Modifier.size(MfIcon.hero),
            )
            Text("Ассистент не настроен", style = MfText.titleMedium)
            Text(
                "Настройте эндпоинт в Настройках — любой OpenAI-совместимый.",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
            )
            Spacer(Modifier.height(MfSpace.s2))
            if (!endpointConfigured) {
                Button(onClick = onOpenSettings, modifier = Modifier.height(MfSize.btnLargeVisual)) {
                    Text("Открыть настройки")
                }
            } else {
                Text(
                    "Эндпоинт добавлен — чат появится в сборке M5.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }
    }
}
