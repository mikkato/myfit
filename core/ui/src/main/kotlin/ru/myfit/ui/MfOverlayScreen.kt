package ru.myfit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Каркас полноэкранного оверлея (порт-шаблон MaOverlayScreen, ТЗ §3.2):
 * затемнённый фон темы, кнопка закрытия слева сверху, контент ниже.
 * Оверлеи (сканер, карточка товара) рендерятся поверх MainScreen по
 * Saver-флагам из Overlays.kt — без navigation-библиотеки.
 *
 * §1.8 «стекло»: тело оверлея — стеклянная подложка (lg-радиус sheet) с
 * внутренним воздухом s4, вместо контента прямо на фоне экрана.
 */
@Composable
fun MfOverlayScreen(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Оверлей рисуется поверх Scaffold: системные бары и NavigationBar
        // (80dp + insets) остаются видимыми снизу — контент обязан их избегать,
        // иначе финальные кнопки форм (напр. «Сохранить») оказываются под панелью.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(bottom = MfSize.navBarH)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = MfSpace.s4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(MfIcons.Close, contentDescription = "Закрыть")
                }
                if (title != null) {
                    androidx.compose.material3.Text(
                        text = title,
                        style = MfText.headlineSmall,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            }
            // Стеклянный лист тела: weight(1f) — остаток колонки; контент
            // сохраняет ColumnScope (вложенные weight-списки работают как раньше).
            // LocalMfInOverlay=true только для контента: вложенные
            // glassCard/FormSection внутри оверлея — no-op, «стекло в стекле»
            // запрещено (аудит 14.12). Стекло самого листа рисуется всегда.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2)
                    .glassCard(MfRadius.shapeLg)
                    .padding(MfSpace.s4),
            ) {
                CompositionLocalProvider(LocalMfInOverlay provides true) {
                    content()
                }
            }
        }
    }
}
