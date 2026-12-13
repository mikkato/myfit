package ru.myfit.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Тип-шкала myfit — дословно UI-DOC §1.2 (FROZEN): системный Roboto, семантические
 * токены `MfType.*`. Числовые токены (displayNumber / numberTable / numberSmall)
 * несут tabular figures через `fontFeatureSettings = "tnum"` (принцип 10, FD-8) —
 * экраны обязаны брать их для КБЖУ/граммов/шагов, а не сырые размеры.
 *
 * Табулярность — часть стиля, а не опция: применять `MfType.tabularNums`
 * (идентичный стиль-маркер) к любому числу, набранному не числовым токеном.
 */
object MfType {

    /** Tabular figures (tnum) — константа для явного применения (принцип 10). */
    val tabularNums: TextStyle = TextStyle(fontFeatureSettings = "tnum")

    private val tnum = "tnum"
    private val roboto = FontFamily.SansSerif // системный Roboto (v1, без загружаемых)

    /** 34/40 Medium + tabular — число ккал в центре кольца (§2.1). */
    val displayNumber = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 34.sp, lineHeight = 40.sp, fontFeatureSettings = tnum,
    )

    /** 24/32 Regular — заголовки пустых состояний (редко). */
    val headline = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Normal,
        fontSize = 24.sp, lineHeight = 32.sp,
    )

    /** 19/25 Medium — заголовок TopAppBar. */
    val titleLarge = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 19.sp, lineHeight = 25.sp,
    )

    /** 16/22 Medium — заголовок секции/карточки. */
    val titleMedium = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 16.sp, lineHeight = 22.sp,
    )

    /** 13/18 Medium — подзаголовки карточек, имена товаров в EntryRow. */
    val titleSmall = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 13.sp, lineHeight = 18.sp,
    )

    /** 16/22 Regular — основной текст чата, значения форм. */
    val bodyLarge = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 22.sp,
    )

    /** 14/20 Regular — текст списков, лейблы таблиц КБЖУ. */
    val bodyMedium = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp,
    )

    /** 12/16 Regular — вспомогательный текст, детали ошибок. */
    val bodySmall = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 16.sp,
    )

    /** 14/20 Medium — текст кнопок. */
    val labelLarge = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 14.sp, lineHeight = 20.sp,
    )

    /** 12/16 Medium — подписи чипов, label поля ввода. */
    val labelMedium = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 16.sp,
    )

    /** 11/14 Medium — текст в бейджах источника (минимальный размер в UI). */
    val labelInline = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 11.sp, lineHeight = 14.sp,
    )

    /** 15/20 Medium + tabular — цифры КБЖУ в строках/таблицах. */
    val numberTable = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 20.sp, fontFeatureSettings = tnum,
    )

    /** 13/18 Regular + tabular — граммы, «остаток ккал». */
    val numberSmall = TextStyle(
        fontFamily = roboto, fontWeight = FontWeight.Normal,
        fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = tnum,
    )
}

/**
 * Material3-обвязка: нативные M3-компоненты (TextField, NavigationBar…)
 * получают шкалу §1.2 через ColorScheme-пару в MyFitTheme. Маппинг ролей M3 →
 * токены §1.2 выбран ближайшим совпадением; экраны пишут `MfType.*` напрямую.
 */
val MfTypography = Typography(
    displaySmall = MfType.displayNumber,
    headlineMedium = MfType.headline,
    headlineSmall = MfType.headline,
    titleLarge = MfType.titleLarge,
    titleMedium = MfType.titleMedium,
    titleSmall = MfType.titleSmall,
    bodyLarge = MfType.bodyLarge,
    bodyMedium = MfType.bodyMedium,
    bodySmall = MfType.bodySmall,
    labelLarge = MfType.labelLarge,
    labelMedium = MfType.labelMedium,
    labelSmall = MfType.labelInline,
)

/**
 * Фасад исторических экранов M1 (MaText-порт): имена до §1.2. Новые экраны
 * берут токены `MfType.*`; алиасы сохранены, чтобы не править чужие файлы
 * (DiaryScreen/MainScreen/MfOverlayScreen) — родитель вычистит после M2-merge.
 */
object MfText {
    val displayNumber: TextStyle get() = MfType.displayNumber
    val headline: TextStyle get() = MfType.headline
    val titleLarge: TextStyle get() = MfType.titleLarge
    val titleMedium: TextStyle get() = MfType.titleMedium
    val titleSmall: TextStyle get() = MfType.titleSmall
    val bodyLarge: TextStyle get() = MfType.bodyLarge
    val bodyMedium: TextStyle get() = MfType.bodyMedium
    val bodySmall: TextStyle get() = MfType.bodySmall
    val labelLarge: TextStyle get() = MfType.labelLarge
    val labelMedium: TextStyle get() = MfType.labelMedium
    val labelInline: TextStyle get() = MfType.labelInline
    val numberTable: TextStyle get() = MfType.numberTable
    val numberSmall: TextStyle get() = MfType.numberSmall

    // ── пре-FROZEN алиасы (только для существующих экранов M1) ─────────────
    val displaySmall: TextStyle get() = MfType.displayNumber
    val headlineMedium: TextStyle get() = MfType.headline
    val headlineSmall: TextStyle get() = MfType.titleLarge
    val labelSmall: TextStyle get() = MfType.labelInline
}
