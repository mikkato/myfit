package ru.myfit.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Токены отступов (UI-DOC §1.3, лесенка база 4): экраны берут значения только
 * отсюда — литералы dp вне файлов токенов запрещены (§6.2 п.2).
 * Алиасы xs..xxl — исторический мост M1 для уже написанных экранов
 * (ScannerScreen); новые коды используют s1..s12, дубль-объект MfSpacing удалён.
 */
object MfSpace {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 20.dp
    val s6 = 24.dp
    val s8 = 32.dp
    val s10 = 40.dp
    val s12 = 48.dp

    // Совместимость M1 (не для нового кода): = s1/s2/s3/s4/s6/s8.
    val xs = s1
    val sm = s2
    val md = s3
    val lg = s4
    val xl = s6
    val xxl = s8
}

/** Радиусы (UI-DOC §1.4): none/xs/sm/md/lg/pill/circle — ровно таблица §1.4. */
object MfRadius {
    val none: Dp = 0.dp
    val xs = 4.dp   // бейджи источника
    val sm = 8.dp   // чипы-фильтры, инпуты-числа
    val md = 12.dp  // карточки, ToolCallCard
    val lg = 16.dp  // bottom sheet, меню
    val shapeXs = RoundedCornerShape(xs)
    val shapeSm = RoundedCornerShape(sm)
    val shapeMd = RoundedCornerShape(md)
    val shapeLg = RoundedCornerShape(lg)
    val pill = RoundedCornerShape(percent = 50)
    val circle = CircleShape
    // §1.8 (новые поля, существующие не меняются): явный алиас карточного
    // радиуса для glassCard() — тот же md, но имя из ТЗ «воздух/стекло».
    val card: Dp = md
    val shapeCard: RoundedCornerShape = shapeMd
}

/** Лестница иконок (UI-DOC §1.6): одна полоса — один размер. */
object MfIcon {
    val inline = 16.dp
    val bar = 24.dp
    val hero = 40.dp
    // §1.8 вставка (пак ui2_*): hero пустых состояний (sparkles/plate) — 64dp;
    // существующие значения не менялись (токены FROZEN, только новое поле).
    val heroEmpty = 64.dp
}

/**
 * Метрики компонентов (UI-DOC §1.7 — полная таблица): хит-зоны ≥ hitMin
 * безусловно (доктрина §5.2/FD-6).
 */
object MfSize {
    val hitMin = 48.dp
    val btnVisual = 40.dp
    val btnHit = 48.dp
    val btnLargeVisual = 48.dp
    val btnLargeHit = 56.dp
    val btnMinWidth = 64.dp
    val iconBtnVisual = 40.dp
    val iconBtnHit = 48.dp
    val inputVisual = 52.dp
    val inputHit = 56.dp
    val rowListMin = 56.dp
    val rowEntryMin = 64.dp
    val chipVisual = 32.dp
    val chipHit = 48.dp
    val badgeH = 20.dp
    val navBarH = 80.dp
    val topBarH = 64.dp
    val fabSize = 56.dp
    val avatarSize = 40.dp
    val avatarHit = 48.dp
    val ringD = 168.dp        // KcalRing (§2.1), масштаб ×min(fontScale,1.5)
    val ringStroke = 14.dp    // дуга факта = трек
    val ringOverStroke = 4.dp // внешняя дуга перерасхода
    val dialogW = 312.dp
    val dialogMaxW = 560.dp
    val stepperBtn = 40.dp
    val stepperBtnHit = 48.dp
    val sliderTrack = 4.dp    // визуал; хит 48 (hitMin)
    val divider = 1.dp        // цвет outlineVariant
    val sheetPeekHalf = 0.5f  // 50 % высоты экрана (ProductCard half)
    // Аудит-хвост M5 п.4: сырые размеры из экранов — в токены.
    val inputTimeField = 96.dp   // инпуты «Часы»/«Минуты» (Настройки→Напоминания)
    val chartMini = 96.dp        // высота мини-графика «Динамики» (hero = ringD)
    val avatarLg = 64.dp         // круг аватара в форме профиля
    // §1.8 «Стекло и воздух» (новые поля): пиктограммы табов/FAB — 27 dp
    // внутри хита 48 (hitMin); аватар TopAppBar — растр без внутренних
    // паддингов, потому и крупнее визуала-вектора 40.
    val tabIcon = 27.dp
    val avatarIcon = 36.dp
    // AMENDMENTS-V1.3 A-3 (новые поля, существующие не меняются): чип-пончик
    // MfDonutChip — диаметр кольца и его stroke. Визуал масштабируется вызывающим
    // по той же доктрине, что кольцо: ×min(fontScale, 1.5).
    val chipDonutD = 44.dp
    val chipDonutStroke = 4.dp
    // Волна унификации (декабрь 2026): нижний воздух под плавающим FAB/навбаром.
    // Правка аудита 13.12: 88 < реального перекрытия (navBarH 80 + нависание
    // FAB fabSize/2 28 = 108dp) — поднято до 112dp (бывш. литерал 88.dp).
    val scrollBottomFab = 112.dp
}

/**
 * §1.8 «Стекло и воздух» (вставка, декабрь 2026): токены стеклянных подложек.
 * Никаких новых цветов палитры §1.1 — прозрачность через alpha существующих
 * ролей (surface / surfaceContainer) и белой кромки; тень rgba(20,22,30,0.10)
 * — единственный служебный литерал, живёт здесь как в токенах (§6.2 п.1/2).
 */
object MfGlass {
    /** alpha подложки: light — surface, dark/amoled — surfaceContainer. */
    const val fillLight = 0.72f
    const val fillDark = 0.66f

    /** верхняя светлая кромка 1dp: white × alpha по режиму темы. */
    const val edgeLight = 0.55f
    const val edgeDark = 0.16f
    val edgeWidth = 1.dp
    val edgeColor: Color = Color(0xFFFFFFFF) // white; alpha добавляется по теме

    /** мягкая тень под стеклом: 6dp, rgba(20,22,30,0.10). */
    val elevation = 6.dp
    val shadowColor: Color = Color(0x1A14161E) // (20,22,30) × 26/255 ≈ 0.10
}

/**
 * Motion-токены (UI-DOC §1.7, FD-25): тайминги только отсюда; при
 * animator duration scale 0 анимации выключаются (MfMotion.enabled).
 */
object MfMotion {
    /** мс */
    val stateShort = 100
    val short = 150
    val medium = 250
    val long = 350
    val ringSweep = 600

    val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}
