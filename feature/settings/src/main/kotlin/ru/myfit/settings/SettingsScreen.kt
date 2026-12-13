package ru.myfit.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfIcons
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.R as UiR
import ru.myfit.ui.glassCard

/**
 * Таб «Настройки» (ТЗ §9.1.3, UI-DOC §3.5): единый скролл-список групп.
 * M3-волна: группа «Активность» с тумблером «Считать шаги» (runtime-запрос
 * ACTIVITY_RECOGNITION — колбэк [onStepsToggle] в :app) и «Данные» с MISS-очередью;
 * строки ИИ (эндпоинты/MCP) — экраны M3/M5, здесь заглушка-текст.
 *
 * §1.8 «стекло и воздух» (вставка декабря 2026): группы лежат на стеклянных
 * подложках (glassCard) вместо строк на фоне; вертикальные паддинги групп s5.
 * Оригинальные пиктограммы пака myfit_ui_* — где есть соответствие пункту
 * («Профиль и нормы»=profile, «Считать шаги»=steps); для пунктов без тайла
 * (Незаполненные коды, Мои товары, Резервная копия, ИИ-заглушка) иконки не
 * выдумываются — строки остаются как есть (§3.5).
 */
@Composable
fun SettingsScreen(
    stepsEnabled: Boolean,
    onStepsToggle: (Boolean) -> Unit,
    onOpenMissQueue: () -> Unit,
    missQueueCount: Int,
    onOpenProfile: () -> Unit,
    onOpenMyProducts: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text("Настройки", style = MfText.titleLarge, modifier = Modifier.padding(vertical = MfSpace.s4))

        // §1.8 «воздух»: паддинги групп s5 (внутри стеклянной подложки).
        SettingsGroup {
            Text("Профиль", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            SettingsRow(
                title = "Профиль и нормы",
                subtitle = "Пол, возраст, рост, активность, цель",
                iconRes = UiR.drawable.myfit_ui_profile,
                onClick = onOpenProfile,
            )
        }

        SettingsGroup {
            Text("Активность", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MfSize.rowListMin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    SettingsLeadingIcon(UiR.drawable.myfit_ui_steps)
                    Column(Modifier.weight(1f)) {
                        Text("Считать шаги", style = MfText.bodyLarge)
                        Text(
                            "Фоновый счётчик на сенсоре устройства",
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
                Switch(checked = stepsEnabled, onCheckedChange = onStepsToggle)
            }
        }

        SettingsGroup {
            Text("Данные", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            SettingsRow(
                title = "Незаполненные коды",
                subtitle = if (missQueueCount > 0) "В очереди: $missQueueCount" else "Очередь пуста",
                onClick = onOpenMissQueue,
            )
            // M3 «Данные» (ТЗ §9.1.5): свои товары и резервная копия — оверлеи (:app).
            SettingsRow(
                title = "Мои товары",
                subtitle = "Свои карточки и переопределения справочных данных",
                onClick = onOpenMyProducts,
            )
            SettingsRow(
                title = "Резервная копия",
                subtitle = "Экспорт и импорт данных в JSON-файл",
                onClick = onOpenBackup,
            )
        }

        SettingsGroup {
            Text("ИИ-ассистент", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            Text(
                "LLM-эндпоинты и MCP-серверы появятся в следующих сборках.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }

        Spacer(Modifier.height(MfSpace.s8))
        AboutScreen()
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Стеклянная подложка группы Настроек (§1.8): паддинги s5, радиус карточки md. */
@Composable
private fun SettingsGroup(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MfSpace.s2)
            .glassCard()
            .padding(MfSpace.s5),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
        content = content,
    )
}

/** Строка списка Настроек (UI-DOC §3.5): rowListMin 56, заголовок + подпись, chevron-иконка. */
@Composable
fun SettingsRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    iconRes: Int? = null,
) {
    val palette = LocalMfPalette.current
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.rowListMin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (iconRes != null) SettingsLeadingIcon(iconRes)
            Column(Modifier.weight(1f)) {
                Text(title, style = MfText.bodyLarge)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
            Icon(
                MfIcons.Info,
                contentDescription = null,
                modifier = Modifier.size(MfIcon.bar),
            )
        }
    }
}

/** Оригинальная пиктограмма пака в начале строки (§1.8): 27dp в хите 48, без tint. */
@Composable
private fun SettingsLeadingIcon(iconRes: Int) {
    Box(
        modifier = Modifier.size(MfSize.hitMin),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(MfSize.tabIcon),
        )
    }
}
