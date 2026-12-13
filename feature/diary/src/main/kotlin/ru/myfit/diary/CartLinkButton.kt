package ru.myfit.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/** Состояние кнопки «Собрать корзину ВкусВилл» (ТЗ §6.3 VK-1, M3). */
enum class CartLinkState {
    /** Готов к нажатию. */
    Idle,

    /** Идёт vkusvill_cart_link_create — кнопка заблокирована, спиннер. */
    Loading,

    /** Ошибка/отказ (русский текст — [errorText]); повтор разрешён. */
    Error,

    /** Ссылка получена — URL открывает родитель (без навигации здесь). */
    Done,
}

/**
 * Кнопка «Собрать корзину ВкусВилл» (ТЗ §6.3 VK-1): только колбэк [onClick] и
 * состояние [state]; вызов VvCatalog.cartLink и открытие URL — ответственность
 * родителя («родителю в проводку»). Визуал 40 / хит 48 (UI-док §1.7, FD-6).
 * Русский текст отказа/ошибки [errorText] показывается под кнопкой.
 */
@Composable
fun CartLinkButton(
    state: CartLinkState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    errorText: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                CartLinkState.Idle, CartLinkState.Error -> OutlinedButton(
                    onClick = onClick,
                    modifier = Modifier.heightIn(min = MfSize.btnHit),
                ) {
                    Text(
                        if (state == CartLinkState.Error) {
                            "Повторить корзину ВкусВилл"
                        } else {
                            "Собрать корзину ВкусВилл"
                        },
                    )
                }
                CartLinkState.Loading -> Button(
                    onClick = onClick, // enabled=false — клик не доходит
                    enabled = false,
                    modifier = Modifier.heightIn(min = MfSize.btnHit),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Text("Собираем…", style = MfText.labelLarge)
                    }
                }
                CartLinkState.Done -> Button(
                    onClick = onClick,
                    modifier = Modifier.heightIn(min = MfSize.btnHit),
                ) {
                    Text("Открыть корзину ВкусВилл")
                }
            }
        }
        if (state == CartLinkState.Error && !errorText.isNullOrBlank()) {
            Text(
                text = errorText,
                style = MfText.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = MfSpace.s2),
            )
        }
    }
}
