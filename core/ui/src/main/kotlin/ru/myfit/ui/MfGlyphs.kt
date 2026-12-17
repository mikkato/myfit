package ru.myfit.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import ru.myfit.ui.R as UiR

/**
 * Глифы интерфейса §1.6/§1.8 (вставка декабря 2026): монохромные alpha-глифы
 * пака ui3_* (белая форма на прозрачном, core/ui drawable-nodpi). Рендер —
 * только через [MfGlyph]: Icon тонирует белую форму tint-ом роли темы (§1.1);
 * tint=Unspecified запрещён — иначе белая форма нечитаема на светлых плашках.
 * Старые пиксель-арт myfit_ui_* из интерфейса убраны совсем (ресурсы оставлены в drawable —
 * вне интерфейса больше нигде не используются). MfIcons (Material-векторы) —
 * только исключения без глифа в паке (крест «Закрыть» — единственное).
 */
object MfGlyph {
    val diary: Int = UiR.drawable.ui3_diary // 14.12: вкладка «Дневник» (tabler notebook)
    val plate: Int = UiR.drawable.ui3_plate
    val chat: Int = UiR.drawable.ui3_chat
    val gear: Int = UiR.drawable.ui3_gear
    val barcode: Int = UiR.drawable.ui3_barcode
    val profile: Int = UiR.drawable.ui3_profile
    val egg: Int = UiR.drawable.ui3_egg
    val salad: Int = UiR.drawable.ui3_salad
    val steak: Int = UiR.drawable.ui3_steak
    val apple: Int = UiR.drawable.ui3_apple
    val plus: Int = UiR.drawable.ui3_plus
    val steps: Int = UiR.drawable.ui3_steps
    val scale: Int = UiR.drawable.ui3_scale
    val chip: Int = UiR.drawable.ui3_chip
    val sparkles: Int = UiR.drawable.ui3_sparkles
    val cloudsync: Int = UiR.drawable.ui3_cloudsync
    val help: Int = UiR.drawable.ui3_help
    val moon: Int = UiR.drawable.ui3_moon
    val glass: Int = UiR.drawable.ui3_glass
    val flame: Int = UiR.drawable.ui3_flame
    val target: Int = UiR.drawable.ui3_target
    val linechart: Int = UiR.drawable.ui3_linechart
    val barchart: Int = UiR.drawable.ui3_barchart
    val heart: Int = UiR.drawable.ui3_heart
    val heartEcg: Int = UiR.drawable.ui3_heart_ecg
    val run: Int = UiR.drawable.ui3_run
    val camera: Int = UiR.drawable.ui3_camera
    val calendar: Int = UiR.drawable.ui3_calendar
    val bell: Int = UiR.drawable.ui3_bell
    val timer: Int = UiR.drawable.ui3_timer
    val stopwatch: Int = UiR.drawable.ui3_stopwatch
    val battery: Int = UiR.drawable.ui3_battery
    val trophy: Int = UiR.drawable.ui3_trophy
    val drop: Int = UiR.drawable.ui3_drop
    val cup: Int = UiR.drawable.ui3_cup
    val watch: Int = UiR.drawable.ui3_watch
    val mappin: Int = UiR.drawable.ui3_mappin
    val mountain: Int = UiR.drawable.ui3_mountain
    val dumbbell: Int = UiR.drawable.ui3_dumbbell
    val kettlebell: Int = UiR.drawable.ui3_kettlebell
    val bike: Int = UiR.drawable.ui3_bike
    val swim: Int = UiR.drawable.ui3_swim
    val rope: Int = UiR.drawable.ui3_rope
    val meditate: Int = UiR.drawable.ui3_meditate
    val bread: Int = UiR.drawable.ui3_bread
    val fish: Int = UiR.drawable.ui3_fish
    val avocado: Int = UiR.drawable.ui3_avocado
    val carrot: Int = UiR.drawable.ui3_carrot
    val banana: Int = UiR.drawable.ui3_banana
    val pie: Int = UiR.drawable.ui3_pie
    val pizza: Int = UiR.drawable.ui3_pizza
    // Шевроны смены дня в шапке Дневника (правка владельца 17.12: стрелки
    // вместо свайпа). Штриховые векторы — корректно красятся tint-ом MfGlyph.
    val chevronLeft: Int = UiR.drawable.ui3_chevron_left
    val chevronRight: Int = UiR.drawable.ui3_chevron_right
    // Filled-двойники трёх табов нижней навигации (duum: неактивный — outline
    // ui3_*, активный — ui3f_*; см. docs/research/2026-12-13-icon-style-research.md §4.1).
    // Пак сгенерирован tools/icons (manifest.json), имена концептов сохранены.
    val diaryFilled: Int = UiR.drawable.ui3f_diary_filled
    val plateFilled: Int = UiR.drawable.ui3f_plate
    val chatFilled: Int = UiR.drawable.ui3f_chat
    val gearFilled: Int = UiR.drawable.ui3f_gear
}

/**
 * Глиф пака ui3_*: Icon(painterResource) с tint роли. Белая alpha-форма
 * обязан быть тонирован (роль §1.1 или явный цвет) — по умолчанию берётся
 * LocalContentColor, как у Material Icon; растр квадратный — Fit.
 */
@Composable
fun MfGlyph(
    glyph: Int,
    desc: String,
    modifier: Modifier = Modifier,
    size: Dp = MfSize.tabIcon,
    tint: androidx.compose.ui.graphics.Color = androidx.compose.material3.LocalContentColor.current,
) {
    Icon(
        painter = painterResource(glyph),
        contentDescription = desc,
        modifier = modifier.then(Modifier.size(size)),
        tint = tint,
    )
}