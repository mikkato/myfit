package ru.myfit.settings

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate

/**
 * «Huawei Health» — страница данных из личного облака Huawei Health (реверс-
 * протокол приватного аккаунта, декабрь 2026): шаги, сон, пульс покоя и
 * взвешивания с умных весов тянутся напрямую из облака аккаунта и пишутся в
 * дневник (шаги/вес provenance 'zip', сон/витальные — по policies дозаполнения).
 *
 * Вход — страница Huawei во встроенном WebView: редирект `hms://redirect_url?code=…`
 * не открывает ни один браузер (схема не зарегистрирована), поэтому код
 * забирается прямо из перехвата редиректа — от пользователя только логин и
 * «Разрешить». state сверяется, PKCE S256 приложен.
 *
 * Волна «для дебилов» (правка владельца 18.12): шаги 1-2 крупными цифрами,
 * одна кнопка на действие, ошибки — русские плашки без стеков.
 */
@Composable
fun HuaweiCloudScreen(
    /** В хранилище живой refresh-токен — показываем секцию синхронизации. */
    authorized: Boolean,
    /** Идёт обмен кода или выгрузка — кнопки заблокированы, статус занят. */
    busy: Boolean,
    /** Русская ошибка последней операции (null — чисто). */
    errorLine: String?,
    /** Русская строка результата последней синхронизации (null — ещё не было). */
    statusLine: String?,
    /** :app готовит PKCE-pending и возвращает URL страницы входа (null — сбой). */
    requestLoginUrl: () -> String?,
    /**
     * Перехваченный WebView URL: :app проверяет state и меняет code на токены.
     * true — код принят, вход завершён (WebView закрывается).
     */
    onRedirect: (String) -> Boolean,
    /** Выгрузить и импортировать последние [days] суток (делает :app на IO). */
    onSync: (Int) -> Unit,
    /** Локальный выход (токены забываются, дневник не трогается). */
    onLogout: () -> Unit,
    /** Правка владельца 19.12: страница «Данные» — все загруженные данные + ИИ-анализ. */
    onOpenData: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var days by rememberSaveable { mutableIntStateOf(7) }
    var loginUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var logoutArmed by rememberSaveable { mutableStateOf(false) }

    // ── Экран входа: страница Huawei в WebView (перехват hms://-редиректа) ──
    val url = loginUrl
    if (url != null) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    "Вход в Huawei",
                    style = MfText.titleMedium,
                    color = Color(palette.onSurface),
                )
                TextButton(
                    onClick = { loginUrl = null },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text("Отмена", color = Color(palette.primary))
                }
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                redirect: android.webkit.WebResourceRequest?,
                            ): Boolean {
                                val target = redirect?.url?.toString() ?: return false
                                // hms://-редирект возврата: ни один обработчик его
                                // не откроет — забираем code ourselves.
                                if (target.startsWith("hms://")) {
                                    if (onRedirect(target)) loginUrl = null
                                    return true
                                }
                                return false
                            }
                        }
                        loadUrl(url)
                    }
                },
            )
        }
        return
    }

    // ── Обычный экран: подключение или синхронизация ─────────────────────────
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = MfSize.scrollBottomFab),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (errorLine != null) {
            MfWarnPlate(errorLine, kind = MfPlateKind.ERROR)
        }

        if (!authorized) {
            FormSection(title = "Подключение Huawei Health") {
                Text(
                    "Приложение заберёт из вашего личного облака Huawei Health шаги, " +
                        "сон, пульс покоя и взвешивания с умных весов и добавит их в " +
                        "дневник. Данные не перезаписывают ручные записи.",
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurfaceVariant),
                )
                StepRow("1", "Нажмите кнопку ниже — откроется страница входа Huawei.")
                StepRow("2", "Войдите в аккаунт и нажмите «Разрешить» — приложение " +
                    "вернётся само, вводить код не нужно.")
                Button(
                    onClick = { loginUrl = requestLoginUrl() },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) {
                    Text(if (busy) "Подключение…" else "Войти в Huawei Health")
                }
            }
        } else {
            FormSection(title = "Синхронизация данных") {
                Text(
                    "Выгрузить за последние сутки:",
                    style = MfText.titleSmall,
                    color = Color(palette.onSurface),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                    listOf(7, 14, 30).forEach { option ->
                        FilterChip(
                            selected = days == option,
                            onClick = { days = option },
                            label = { Text("$option дн.") },
                        )
                    }
                }
                Button(
                    onClick = { onSync(days) },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) {
                    Text(if (busy) "Идёт выгрузка…" else "Синхронизировать")
                }
                if (statusLine != null) {
                    Text(
                        statusLine,
                        style = MfText.bodyMedium,
                        color = Color(palette.primary),
                    )
                }
                Text(
                    "Шаги и вес пишутся как импортированные (источник — облако); " +
                        "ручные записи и данные Health Connect не перезаписываются.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }

            FormSection(title = "Аккаунт") {
                Text(
                    "Сессия Huawei активна (обновляется автоматически, до 180 дней).",
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurface),
                )
                TextButton(
                    onClick = {
                        if (logoutArmed) {
                            onLogout()
                            logoutArmed = false
                        } else {
                            logoutArmed = true
                        }
                    },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text(
                        if (logoutArmed) "Нажмите ещё раз — выйти из Huawei" else "Выйти из Huawei",
                        color = Color(palette.kcalOver),
                    )
                }
            }
        }

        // Правка владельца 19.12: «Данные» — все загруженные данные программы
        // (шаги/сон/вес/витальные, включая Huawei) + анализ через ИИ.
        Button(
            onClick = onOpenData,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.btnLargeHit),
        ) { Text("Данные") }
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Шаг инструкции «для чайников»: крупная цифра + текст (копия приватного
 *  StepRow из SyncScreen — прецедент переноса не поднят в core/ui). */
@Composable
private fun StepRow(number: String, text: String) {
    val palette = LocalMfPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
        Text(
            number,
            style = MfText.titleLarge,
            color = Color(palette.primary),
        )
        Text(
            text,
            style = MfText.bodyMedium,
            color = Color(palette.onSurface),
        )
    }
}
