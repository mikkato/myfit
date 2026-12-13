package ru.myfit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Тип-шкала myfit (порт-шаблон MaText, ТЗ §3.2): семантические роли вместо
 * сырых размеров. Экраны берут стили только отсюда.
 */
val MfTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    ),
)

/** Фасад: экраны пишут MfText.headlineSmall и т.д. (зеркало MaText донора). */
object MfText {
    val displaySmall: TextStyle
        @Composable get() = MaterialTheme.typography.displaySmall
    val headlineMedium: TextStyle
        @Composable get() = MaterialTheme.typography.headlineMedium
    val headlineSmall: TextStyle
        @Composable get() = MaterialTheme.typography.headlineSmall
    val titleLarge: TextStyle
        @Composable get() = MaterialTheme.typography.titleLarge
    val titleMedium: TextStyle
        @Composable get() = MaterialTheme.typography.titleMedium
    val titleSmall: TextStyle
        @Composable get() = MaterialTheme.typography.titleSmall
    val bodyLarge: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge
    val bodyMedium: TextStyle
        @Composable get() = MaterialTheme.typography.bodyMedium
    val bodySmall: TextStyle
        @Composable get() = MaterialTheme.typography.bodySmall
    val labelLarge: TextStyle
        @Composable get() = MaterialTheme.typography.labelLarge
    val labelSmall: TextStyle
        @Composable get() = MaterialTheme.typography.labelSmall
}
