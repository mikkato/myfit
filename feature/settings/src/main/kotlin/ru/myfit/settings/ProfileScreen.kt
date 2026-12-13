package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.model.Norms
import ru.myfit.model.Profile
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfType

/**
 * Экран профиля (ТЗ §9.1.2, M1 — placeholder): показывает профиль и карточку
 * нормы ВОО×КФА. Формы редактирования (пол/дата/рост/активность/формула/цель),
 * вес-график и импорт данных — далее по M1/M4.
 */
@Composable
fun ProfileScreen(
    profile: Profile?,
    norms: Norms?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text("Профиль", style = MfType.titleLarge)
        if (profile == null) {
            Text(
                "Профиль не заполнен — укажите пол, дату рождения и рост.",
                style = MfType.bodyMedium,
            )
        } else {
            Text(
                "Пол: ${if (profile.sex == ru.myfit.model.Sex.MALE) "мужской" else "женский"} · " +
                    "Рост: ${profile.heightCm.toInt()} см · " +
                    "Активность: ${profile.activity.factor}",
                style = MfType.bodyLarge,
            )
        }
        NormsCard(norms, profile)
        Spacer(Modifier.height(MfSpace.s2))
        Text(
            "Формы редактирования и вес-график появятся в следующих сборках M1.",
            style = MfType.bodySmall,
        )
    }
}

/**
 * Карточка «ВОО × КФА = норма» с расшифровкой (UI-DOC §2.7, ТЗ §9.1.2).
 * Итог берётся из [norms] (результат NormsCalculator по профилю — не константа);
 * при ручном переопределении ([Profile.targetKcalOverride]) строка итога
 * помечается «вручную»; при needsFloorWarning (пол РПП 1200/1500, ТЗ §5.5
 * C-11) — плашка bannerErrBg под итогом, не блокирует (UI-DOC §8.7).
 */
@Composable
fun NormsCard(norms: Norms?, profile: Profile? = null) {
    val palette = LocalMfPalette.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(palette.surfaceContainer)),
        shape = MfRadius.shapeMd,
    ) {
        Column(modifier = Modifier.padding(MfSpace.s4)) {
            Text("Норма калорий", style = MfType.titleMedium)
            Spacer(Modifier.height(MfSpace.s2))
            if (norms == null) {
                Text("Заполните профиль — норма рассчитается автоматически.", style = MfType.bodyMedium)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Базовый обмен", style = MfType.bodyMedium)
                    Text("${norms.bmr.toInt()} ккал", style = MfType.numberTable)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Коэффициент активности", style = MfType.bodyMedium)
                    Text("× ${norms.kfa}", style = MfType.numberTable)
                }
                Spacer(Modifier.height(MfSpace.s2))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val manual = profile?.targetKcalOverride != null
                    Text(
                        if (manual) "Итоговая норма (вручную)" else "Итоговая норма",
                        style = MfType.titleMedium,
                    )
                    Text("${norms.targetKcal.toInt()} ккал", style = MfType.titleMedium)
                }
                Spacer(Modifier.height(MfSpace.s1))
                Text(
                    "Макросы: Б ${norms.proteinG.toInt()} · Ж ${norms.fatG.toInt()} · " +
                        "У ${norms.carbG.toInt()} г",
                    style = MfType.bodySmall,
                )
                if (norms.needsFloorWarning) {
                    Spacer(Modifier.height(MfSpace.s3))
                    // Плашка пола РПП (не блокирует): bannerErrBg/bannerErrText §1.1.
                    Text(
                        "Ниже безопасного минимума (1200 ккал для женщин, 1500 для мужчин). " +
                            "Слишком низкая норма вредит здоровью — при сомнениях обратитесь к специалисту.",
                        style = MfType.bodySmall,
                        color = Color(palette.bannerErrText),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(palette.bannerErrBg), MfRadius.shapeSm)
                            .padding(MfSpace.s3),
                    )
                }
            }
        }
    }
}
