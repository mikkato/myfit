package ru.myfit.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.myfit.ui.MfText

/**
 * Экран «О программе» (ТЗ §9.1.5, M1 — каркас): версия + лицензионная атрибуция
 * (CameraX Apache-2.0, zxing-cpp Apache-2.0, ODbL «данные: Open Food Facts»).
 * Полный список лицензий — M5 (AboutScreen наполняется вместе с экспортом).
 */
@Composable
fun AboutScreen(versionName: String = "0.1.0", modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("О приложении", style = MfText.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text("myfit v$versionName", style = MfText.bodyLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "Данные товаров: Open Food Facts (ODbL), ВкусВилл MCP.\n" +
                    "CameraX и zxing-cpp — Apache-2.0. Все данные о здоровье остаются на устройстве.",
                style = MfText.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
