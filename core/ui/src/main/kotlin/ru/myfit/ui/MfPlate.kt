package ru.myfit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Волна «унификация интерфейса» (декабрь 2026): предупреждающие плашки,
 * пустые состояния и бейджи — общие компоненты вместо пяти приватных копий
 * (SyncScreen/BackupScreen/ReportProgressView/ReportPreviewView/ReportsScreen).
 */

/** Категория плашки: предупреждение (bannerWarn) или ошибка (bannerErr). */
enum class MfPlateKind { WARN, ERROR }

/**
 * Предупреждающая плашка (донор — SyncScreen.SyncWarnPlate): фон/текст ролей
 * палитры, радиус md, паддинг s3. WARN — bannerWarnBg/bannerWarnText,
 * ERROR — bannerErrBg/bannerErrText (§1.1).
 */
@Composable
fun MfWarnPlate(
    text: String,
    kind: MfPlateKind = MfPlateKind.WARN,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Text(
        text,
        style = MfText.bodySmall,
        color = Color(if (kind == MfPlateKind.ERROR) palette.bannerErrText else palette.bannerWarnText),
        modifier = modifier
            .fillMaxWidth()
            .background(
                Color(if (kind == MfPlateKind.ERROR) palette.bannerErrBg else palette.bannerWarnBg),
                RoundedCornerShape(MfRadius.md),
            )
            .padding(MfSpace.s3),
    )
}

/**
 * Пустое состояние (доноры — AssistantEmptyScreen / EmptyHero «Динамики»):
 * hero-глиф 64dp + русская подпись bodyMedium цвета onSurfaceVariant.
 */
@Composable
fun MfEmptyState(
    glyph: Int,
    text: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = MfSpace.s8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        MfGlyph(
            glyph = glyph,
            desc = "",
            size = MfIcon.heroEmpty,
            tint = Color(palette.onSurfaceVariant),
        )
        Text(
            text,
            style = MfText.bodyMedium,
            color = Color(palette.onSurfaceVariant),
            //multiline-подпись центрируется целиком (аудит 13.12: вторая строка
            // прижималась к левому краю широкого текстового бокса).
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** Бейдж источника (UI-DOC §1.4: badgeH + shapeXs + labelInline; донор — «Мои товары»). */
@Composable
fun MfBadge(text: String, containerArgb: Int, onContainerArgb: Int) {
    Box(
        modifier = Modifier
            .height(MfSize.badgeH)
            .background(Color(containerArgb), MfRadius.shapeXs)
            .padding(horizontal = MfSpace.s1),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MfText.labelInline,
            color = Color(onContainerArgb),
        )
    }
}
