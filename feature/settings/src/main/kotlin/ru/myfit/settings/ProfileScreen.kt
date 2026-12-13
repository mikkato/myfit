package ru.myfit.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.myfit.model.Norms
import ru.myfit.model.Profile
import ru.myfit.ui.MfText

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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Профиль", style = MfText.headlineMedium)
        if (profile == null) {
            Text(
                "Профиль не заполнен — укажите пол, дату рождения и рост.",
                style = MfText.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                "Пол: ${if (profile.sex == ru.myfit.model.Sex.MALE) "мужской" else "женский"} · " +
                    "Рост: ${profile.heightCm.toInt()} см · " +
                    "Активность: ${profile.activity.factor}",
                style = MfText.bodyLarge,
            )
        }
        NormsCard(norms)
        Spacer(Modifier.height(8.dp))
        Text(
            "Формы редактирования и вес-график появятся в следующих сборках M1.",
            style = MfText.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Карточка «ВОО × КФА = норма» с расшифровкой (ТЗ §9.1.2). */
@Composable
fun NormsCard(norms: Norms?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Норма калорий", style = MfText.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (norms == null) {
                Text("Заполните профиль — норма рассчитается автоматически.", style = MfText.bodyMedium)
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ВОО (Ваш основной обмен)", style = MfText.bodyMedium)
                    Text("${norms.bmr.toInt()} ккал", style = MfText.bodyMedium)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Активность (КФА)", style = MfText.bodyMedium)
                    Text("× ${norms.kfa}", style = MfText.bodyMedium)
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Цель", style = MfText.titleMedium)
                    Text("${norms.targetKcal.toInt()} ккал", style = MfText.titleMedium)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Б ${norms.proteinG.toInt()} г · Ж ${norms.fatG.toInt()} г · У ${norms.carbG.toInt()} г",
                    style = MfText.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
