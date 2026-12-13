package ru.myfit.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Экран «О программе» (ТЗ §9.1.5, M1 — каркас): версия + лицензионная атрибуция
 * (CameraX Apache-2.0, zxing-cpp Apache-2.0, ODbL «данные: Open Food Facts»).
 * Полный список лицензий — M5 (AboutScreen наполняется вместе с экспортом).
 */
@Composable
fun AboutScreen(versionName: String = "0.1.0", modifier: Modifier = Modifier) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glassCard()
            .padding(MfSpace.s4),
    ) {
        Text("О приложении", style = MfText.titleMedium)
        Spacer(Modifier.height(MfSpace.s2))
        Text("myfit v$versionName", style = MfText.bodyLarge)
        Spacer(Modifier.height(MfSpace.s2))
        Text(
            "Данные товаров: Open Food Facts (ODbL), ВкусВилл MCP.\n" +
                "CameraX и zxing-cpp — Apache-2.0. Все данные о здоровье остаются на устройстве.",
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
        )
    }
}
