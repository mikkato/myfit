package ru.myfit.settings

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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Таб «Настройки» (ТЗ §9.1.3, UI-DOC §3.5): единый скролл-список групп.
 * M3-волна: группа «Активность» с тумблером «Считать шаги» (runtime-запрос
 * ACTIVITY_RECOGNITION — колбэк [onStepsToggle] в :app) и «Данные» с MISS-очередью;
 * строки ИИ (эндпоинты/MCP) — экраны M3/M5, здесь заглушка-текст.
 *
 * §1.8 «стекло и воздух» (вставка декабря 2026): группы лежат на стеклянных
 * подложках (glassCard) вместо строк на фоне; вертикальные паддинги групп s5.
 * Пак ui2_* (декабрь 2026): у всех строк ведущие глифы по смыслу; хвостовой
 * chevron «i» убран (галф-стрелки в паке нет — Cleaner без неё).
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
                glyph = MfGlyph.profile,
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
                    SettingsLeadingIcon(MfGlyph.steps)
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
                glyph = MfGlyph.barcode,
                onClick = onOpenMissQueue,
            )
            // M3 «Данные» (ТЗ §9.1.5): свои товары и резервная копия — оверлеи (:app).
            SettingsRow(
                title = "Мои товары",
                subtitle = "Свои карточки и переопределения справочных данных",
                glyph = MfGlyph.plate,
                onClick = onOpenMyProducts,
            )
            SettingsRow(
                title = "Резервная копия",
                subtitle = "Экспорт и импорт данных в JSON-файл",
                glyph = MfGlyph.chip,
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
    glyph: Int? = null,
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
            if (glyph != null) SettingsLeadingIcon(glyph)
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
        }
    }
}

/** Ведущий ui2-глиф строки (§1.6): 24dp в хите 48, tint onSurfaceVariant. */
@Composable
private fun SettingsLeadingIcon(glyph: Int) {
    val palette = LocalMfPalette.current
    Box(
        modifier = Modifier.size(MfSize.hitMin),
        contentAlignment = Alignment.Center,
    ) {
        MfGlyph(
            glyph = glyph,
            desc = "",
            size = MfIcon.bar,
            tint = Color(palette.onSurfaceVariant),
        )
    }
}