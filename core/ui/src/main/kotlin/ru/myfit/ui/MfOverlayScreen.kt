package ru.myfit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Каркас полноэкранного оверлея (порт-шаблон MaOverlayScreen, ТЗ §3.2):
 * затемнённый фон темы, кнопка закрытия слева сверху, контент ниже.
 * Оверлеи (сканер, карточка товара) рендерятся поверх MainScreen по
 * Saver-флагам из Overlays.kt — без navigation-библиотеки.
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
        Column(modifier = Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
            content()
        }
    }
}
