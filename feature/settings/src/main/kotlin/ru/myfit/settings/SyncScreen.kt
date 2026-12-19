package ru.myfit.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.glassCard

/**
 * План «Загрузить с Диска» (замораживает результат `SyncEngine.planPull()`,
 * маппит :app; даты — русские строки снаружи, экран про формат не знает).
 *
 * @param remoteExportedAtLabel дата копии на Диске (`exported_at`), напр. «1 декабря 2026, 14:03».
 * @param localLabel дата последней локальной выгрузки (null — выгрузок не было).
 * @param newerRemote true — копия на Диске новее последних локальных выгрузок.
 */
data class SyncPullPlanUi(
    val remoteExportedAtLabel: String,
    val localLabel: String?,
    val newerRemote: Boolean,
)

/** Состояние авторизации панели (С §5.3; состояние считает :app, экран рисует). */
sealed interface SyncAuthState {
    /** OAuth-клиент не собран (BuildConfig YANDEX_CLIENT_ID пуст). */
    object NotConfigured : SyncAuthState

    /** Авторизации нет — видна кнопка входа. */
    object NotLoggedIn : SyncAuthState

    /** Браузер открыт, ждём возврат `myfit://oauth?code=…` (S §5.2). */
    object WaitingCode : SyncAuthState

    /** Токены есть; [accountLabel] — имя аккаунта Яндекса. */
    data class LoggedIn(val accountLabel: String) : SyncAuthState
}

// ── Замороженные тексты (§5.3/§5.4/§5.5; все русские, без Material-иконок) ──

/** Плашка не настроенного клиента (правка 18.12: клиент вводится в приложении). */
const val SYNC_NOT_CONFIGURED_PLATE =
    "OAuth-клиент не настроен — введите ClientID вашего приложения " +
        "Яндекса ниже или создайте его на oauth.yandex.ru/client/new"

/** Вводная + строка R10 (дословно заморожена §5.3 «Не авторизован»). */
const val SYNC_NOT_LOGGED_IN_LINE =
    "Копии дневника, веса и шагов на Яндекс Диске. Данные хранятся на Яндекс " +
        "Диске без дополнительного шифрования."

/** Строка R10 отдельно (§5.3/ТЗ R10): показывается и после входа. */
const val SYNC_NO_ENCRYPTION_LINE =
    "Данные хранятся на Яндекс Диске без дополнительного шифрования."

const val SYNC_WAITING_PLATE = "Откройте разрешение в браузере…"
const val SYNC_LOGIN_BUTTON = "Войти в Yandex.Disk"
const val SYNC_CANCEL_BUTTON = "Отменить"
const val SYNC_LOGOUT_BUTTON = "Выйти"
// Правка 13.12 (владельец): при смене Яндекс-аккаунта/Диска вход должен быть
// доступен и из авторизованного состояния — панель не должна «запирать»
// пользователя на старом токене.
const val SYNC_RELOGIN_BUTTON = "Сменить аккаунт Яндекса"
const val SYNC_PUSH_BUTTON = "Выгрузить на Диск"
const val SYNC_PUSH_BUTTON_BUSY = "Синхронизация…"
const val SYNC_PULL_BUTTON = "Загрузить с Диска"
const val SYNC_CODE_FIELD_LABEL = "Код из адресной строки (myfit://oauth?code=…)"
const val SYNC_CHECK_CODE_BUTTON = "Проверить код"
const val SYNC_PULL_DIALOG_TITLE = "Загрузить копию с Диска?"
/** Подсказка зоны «Копии» (правка UI 13.12): зачем две кнопки. */
const val SYNC_PULL_DIALOG_BODY_HINT_COPIES =
    "Выгрузка отправляет ваши данные на Диск, загрузка возвращает копию с Диска."
const val SYNC_PULL_DIALOG_BODY_SUFFIX =
    " Данные будут слиты: последняя копия побеждает, локальные записи не удаляются."
const val SYNC_PULL_WARN_OLDER = "Копия на Диске старше ваших последних выгрузок."
const val SYNC_PULL_CONFIRM_BUTTON = "Загрузить и применить"
const val SYNC_PULL_DISMISS_BUTTON = "Отмена"
const val SYNC_LAST_SYNC_PREFIX = "Последняя синхронизация: "
const val SYNC_NEVER_SYNCED = "Синхронизация ещё не выполнялась"

// Подсказка ручного токена в зоне входа (fallback S-14): страница создания
// OAuth-приложения Яндекса — туда ведёт ссылка под кнопкой входа.
const val SYNC_TOKEN_PAGE_URL = "https://oauth.yandex.ru/client/new"
const val SYNC_TOKEN_MANUAL_HINT =
    "Получить токен вручную: https://oauth.yandex.ru/client/new — " +
        "сгенерируйте токен с правами Яндекс.Диск и вставьте ниже"
const val SYNC_TOKEN_LINK_TEXT = "Как получить токен? Открыть oauth.yandex.ru"
const val SYNC_TOKEN_LINK_UNAVAILABLE =
    "Не удалось открыть браузер — откройте oauth.yandex.ru/client/new вручную."

// Правка 18.12: единственный redirect URI приложения — его пользователь
// вставляет в настройках OAuth-приложения Яндекса (мастер шага 2 копирует).
const val SYNC_REDIRECT_URI = "myfit://oauth"

/** Видимые секции панели (чистая логика — покрыта SyncScreenLogicTest). */
enum class SyncSection {
    WARN_NOT_CONFIGURED,
    LOGIN_BUTTON,
    WAITING_PLATE,
    CANCEL_BUTTON,
    MANUAL_CODE,
    // Правка 19.12: главный путь — вставка готового токена (инструкция на экране).
    TOKEN_PASTE,
    STATUS_LINE,
    RELOGIN_BUTTON,
    PUSH_BUTTON,
    PULL_BUTTON,
    LOGOUT_BUTTON,
    PULL_DIALOG,
}

// ── Тексты токена (правка владельца 19.12; заморожены, как прочие кнопки) ────
const val SYNC_TOKEN_FIELD_LABEL = "Токен Яндекс.Диска (access_token)"
const val SYNC_APPLY_TOKEN_BUTTON = "Проверить и подключить"
const val SYNC_TOKEN_HOWTO_TITLE = "Как получить токен (2 минуты, один раз)"
val SYNC_TOKEN_HOWTO_STEPS = listOf(
    "1. Откройте oauth.yandex.ru/client/new и войдите в свой Яндекс.",
    "2. Название — любое (например «MyFit»). В поле «Допустимые redirect URI» " +
        "вставьте ровно: myfit://oauth",
    "3. Права: включите ВСЕ доступы Яндекс.Диска (чтение, запись, папка " +
        "приложения, сведения о Диске).",
    "4. Нажмите «Создать приложение» — скопируйте «Идентификатор приложения " +
        "(ClientID)» в поле ClientID в шаге 3 выше и сохраните.",
    "5. Откройте в браузере адрес: " +
        "oauth.yandex.ru/authorize?response_type=token&client_id=ВАШ_CLIENTID " +
        "— нажмите «Разрешить».",
    "6. В адресной строке появится строка вида …#access_token=XXXX&expires_in=… " +
        "— скопируйте всё, что идёт СРАЗУ ПОСЛЕ access_token= и ДО первого &. " +
        "Это ваш токен.",
    "7. Вставьте токен в поле ниже и нажмите «Проверить и подключить».",
)

/** Какие секции показывает панель в данном состоянии (§5.3/§5.4/§5.5). */
fun syncVisibleSections(
    authState: SyncAuthState,
    pullPlan: SyncPullPlanUi? = null,
    reloginPending: Boolean = false,
): List<SyncSection> {
    val base = when (authState) {
        SyncAuthState.NotConfigured ->
            listOf(
                SyncSection.WARN_NOT_CONFIGURED,
                SyncSection.TOKEN_PASTE,
                SyncSection.LOGIN_BUTTON,
            )
        SyncAuthState.NotLoggedIn ->
            listOf(SyncSection.TOKEN_PASTE, SyncSection.LOGIN_BUTTON)
        SyncAuthState.WaitingCode -> listOf(
            SyncSection.WAITING_PLATE,
            SyncSection.MANUAL_CODE,
            SyncSection.CANCEL_BUTTON,
        )
        // LoggedIn: постоянная кнопка перевхода (правка 13.12). Пока висит
        // незавершённый PKCE перевхода — показываем плашку ожидания и «Отменить»;
        // push/pull остаются доступны на старых токенах до обмена.
        // Правка 19.12: поле токена остаётся видимым — им меняют протухший токен.
        is SyncAuthState.LoggedIn -> buildList {
            add(SyncSection.STATUS_LINE)
            if (reloginPending) {
                add(SyncSection.WAITING_PLATE)
                add(SyncSection.MANUAL_CODE)
                add(SyncSection.CANCEL_BUTTON)
            }
            add(SyncSection.PUSH_BUTTON)
            add(SyncSection.PULL_BUTTON)
            add(SyncSection.TOKEN_PASTE)
            add(SyncSection.RELOGIN_BUTTON)
            add(SyncSection.LOGOUT_BUTTON)
        }
    }
    // Диалог подтверждения pull живёт только в авторизованном состоянии (S-7).
    return if (pullPlan != null && authState is SyncAuthState.LoggedIn) {
        base + SyncSection.PULL_DIALOG
    } else {
        base
    }
}

/** Строки статуса под заголовком: состояние + (если есть) русская ошибка (§5.3). */
fun syncStatusLines(
    authState: SyncAuthState,
    lastSyncAt: String?,
    errorLine: String? = null,
): List<String> {
    val lines = when (authState) {
        SyncAuthState.NotConfigured -> listOf(SYNC_NOT_CONFIGURED_PLATE)
        SyncAuthState.NotLoggedIn -> listOf(SYNC_NOT_LOGGED_IN_LINE)
        SyncAuthState.WaitingCode -> listOf(SYNC_WAITING_PLATE)
        is SyncAuthState.LoggedIn -> listOf(syncStatusLabel(lastSyncAt))
    }
    return if (!errorLine.isNullOrBlank()) lines + errorLine else lines
}

/** Строка «Последняя синхронизация: <дата>» / «Ещё не выполнялась» (§5.3). */
fun syncStatusLabel(lastSyncAt: String?): String =
    if (lastSyncAt.isNullOrBlank()) SYNC_NEVER_SYNCED else SYNC_LAST_SYNC_PREFIX + lastSyncAt

/** Кнопка входа активна только при настроенном клиенте и без busy (§5.2 п.1). */
fun syncLoginEnabled(authState: SyncAuthState, busy: Boolean): Boolean =
    authState != SyncAuthState.NotConfigured && !busy

/** Кнопки выгрузки/загрузки/выхода блокируются на время операции (§5.3 «Занято»). */
fun syncActionsEnabled(busy: Boolean): Boolean = !busy

/** «Проверить код» активна с непустым кодом и без busy (§5.4). */
fun syncManualCodeEnabled(manualCode: String, busy: Boolean): Boolean =
    manualCode.isNotBlank() && !busy

/** Подпись кнопки push: busy → «Синхронизация…» (паттерн busy HuaweiImportScreen). */
fun syncPushLabel(busy: Boolean): String =
    if (busy) SYNC_PUSH_BUTTON_BUSY else SYNC_PUSH_BUTTON

/** Тело диалога pull: «Копия от <дата>. Данные будут слиты…» (§5.5). */
fun syncPullDialogBody(plan: SyncPullPlanUi): String =
    "Копия от ${plan.remoteExportedAtLabel}." + SYNC_PULL_DIALOG_BODY_SUFFIX

/** Warn-плашка диалога: копия на Диске старше локальных (S-7/§5.5), null — не нужна. */
fun syncPullDialogWarn(plan: SyncPullPlanUi): String? =
    if (!plan.newerRemote) SYNC_PULL_WARN_OLDER else null

/**
 * Строка шага мастера подключения (правка 18.12): крупный номер в кружке +
 * текст шага + опциональное действие справа. Простая визуальная нумерация —
 * «для чайников»: порядок читается без вдумчивого чтения.
 */
@Composable
private fun StepRow(
    number: String,
    text: String,
    action: @Composable (() -> Unit)? = null,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text(
            number,
            style = MfText.titleMedium,
            color = Color(palette.primary),
            modifier = Modifier
                .size(MfSize.avatarIcon)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(Color(palette.primaryContainer))
                .padding(top = 2.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
        ) {
            Text(
                text,
                style = MfText.bodyMedium,
                color = Color(palette.onSurface),
            )
            action?.invoke()
        }
    }
}

/**
 * Панель «Синхронизация» (SYNC-DESIGN §5, S-12): чистый оверлей-контент —
 * состояния авторизации, вход/ожидание кода, ручной код (S-14), выгрузка,
 * диалог подтверждения pull (S-7), выход (S-10). Сеть, Intent'ы, репозитории —
 * в `:app` (тот же разделитель, что `BackupScreen(onExportTo, onImportFrom)`).
 *
 * @param onLogin тап «Войти в Yandex.Disk» — :app строит PKCE и открывает браузер.
 * @param onCancelLogin «Отменить» в состоянии ожидания — сброс waitingForCode/yd_pkce_*.
 * @param onPush «Выгрузить на Диск» (push делает :app на IO).
 * @param onConfirmPull «Загрузить с Диска» — :app считает planPull() и заполняет [pullPlan].
 * @param onPullConfirmed «Загрузить и применить» в диалоге — метка подтверждённой копии.
 * @param onManualCode «Проверить код» — тот же exchangeCode(code, verifier) без state-сверки (R2).
 * @param onLogout «Выйти» — revoke + удаление токенов (файлы на Диске не трогаем).
 * @param onDismissPull «Отмена» в диалоге pull.
 * @param authState состояние авторизации (§5.3).
 * @param statusMessage статус последней операции (по-русски; null — ещё не было).
 * @param lastSyncAt русская дата+время последней синхронизации ( externally ), null — не выполнялась.
 * @param busy идёт сетевая операция — все кнопки disabled, push → «Синхронизация…».
 * @param pullPlan план pull (null — диалог скрыт); показывается, только когда LoggedIn.
 * @param errorLine русская ошибка последней операции (§5.3 «Ошибка»), null — чисто.
 */
@Composable
fun SyncScreen(
    onLogin: () -> Unit,
    onCancelLogin: () -> Unit,
    onPush: () -> Unit,
    onConfirmPull: () -> Unit,
    onPullConfirmed: (String) -> Unit,
    onManualCode: (String) -> Unit,
    onLogout: () -> Unit,
    onDismissPull: () -> Unit,
    authState: SyncAuthState,
    busy: Boolean,
    statusMessage: String? = null,
    lastSyncAt: String? = null,
    pullPlan: SyncPullPlanUi? = null,
    errorLine: String? = null,
    // Правка 13.12: висит незавершённый PKCE перевхода из LoggedIn (смена Диска).
    reloginPending: Boolean = false,
// Правка 18.12: ClientID, введённый пользователем, в виде маски («…abc123»);
// null — клиент не настроен (мастер показывает пошаговую инструкцию).
    clientIdMasked: String? = null,
    onSaveClient: ((String) -> Unit)? = null,
    // Правка 19.12: главный путь подключения — вставка готового токена.
    // null — хост не подключил (тесты/хосты без проверки).
    onApplyToken: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val sections = syncVisibleSections(authState, pullPlan, reloginPending)
    var manualCode by rememberSaveable { mutableStateOf("") }
    var clientIdInput by rememberSaveable { mutableStateOf("") }
    var clientIdSaved by rememberSaveable { mutableStateOf(false) }
    var uriCopied by rememberSaveable { mutableStateOf(false) }
    var clientPageError by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4)
            .padding(top = MfSpace.s2, bottom = MfSize.scrollBottomFab),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        // Зона предупреждений (не настроенный клиент / ожидание браузера) —
        // отдельные плашки над карточками, §5.3.
        if (SyncSection.WARN_NOT_CONFIGURED in sections) {
            MfWarnPlate(SYNC_NOT_CONFIGURED_PLATE)
        }
        if (SyncSection.WAITING_PLATE in sections) {
            MfWarnPlate(SYNC_WAITING_PLATE)
        }

        // ── OAuth-клиент: пошаговая инструкция (правка владельца 18.12) ─────
        // «Идеально и для чайников»: шаги 1-2-3 крупными цифрами, кнопка
        // открытия страницы Яндекса, копирование redirect URI в один тап,
        // статус «клиент настроен» с маской. Client Secret не запрашивается —
        // вход по authorization code + PKCE, публичный клиент секрета не имеет.
        if (onSaveClient != null) {
            FormSection(title = "Подключение Яндекс.Диска") {
                val ctx = LocalContext.current
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                // Статус: клиент уже настроен — показываем маску и не просим
                // вводить заново (поле — только для замены).
                if (clientIdMasked != null) {
                    Text(
                        "✓ Клиент настроен (…${clientIdMasked.takeLast(6)}). " +
                            "Можно нажимать «Войти в Yandex.Disk» ниже.",
                        style = MfText.bodyMedium,
                        color = Color(palette.primary),
                    )
                } else {
                    Text(
                        "Подключение ещё не настроено. Выполните три шага ниже — " +
                            "это один раз и меньше минуты.",
                        style = MfText.bodyMedium,
                        color = Color(palette.onSurface),
                    )
                }
                StepRow("1", "Откройте страницу создания приложения Яндекса") {
                    TextButton(
                        onClick = {
                            clientPageError = try {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(SYNC_TOKEN_PAGE_URL)),
                                )
                                false
                            } catch (_: ActivityNotFoundException) {
                                true
                            }
                        },
                        modifier = Modifier.heightIn(min = MfSize.hitMin),
                    ) {
                        Text("Открыть oauth.yandex.ru",
                            color = Color(palette.link), maxLines = 1)
                    }
                }
                if (clientPageError) {
                    Text(
                        SYNC_TOKEN_LINK_UNAVAILABLE,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                StepRow("2", "Внизу страницы, в поле «Допустимые redirect URI», " +
                        "вставьте это значение:") {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(SYNC_REDIRECT_URI))
                            uriCopied = true
                        },
                        modifier = Modifier.heightIn(min = MfSize.btnHit),
                    ) {
                        Text(if (uriCopied) "Скопировано ✓" else SYNC_REDIRECT_URI,
                            maxLines = 1)
                    }
                }
                Text(
                    "Там же включите доступ «Яндекс.Диск: изменение и создание " +
                        "файлов» и нажмите «Создать приложение».",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
                StepRow("3", "Скопируйте «Идентификатор приложения (ClientID)» " +
                        "со страницы и вставьте сюда:") {
                }
                OutlinedTextField(
                    value = clientIdInput,
                    onValueChange = { clientIdInput = it.filter { c -> !c.isWhitespace() } },
                    label = { Text("ClientID — длинный набор букв и цифр") },
                    singleLine = true,
                    placeholder = { Text("например: 12345abc6789de0f…") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.inputHit),
                )
                OutlinedButton(
                    onClick = {
                        onSaveClient(clientIdInput)
                        clientIdSaved = true
                        clientIdInput = ""
                    },
                    enabled = clientIdInput.length >= 10,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnHit),
                ) { Text("Сохранить ClientID") }
                if (clientIdSaved) {
                    Text(
                        "✓ Готово. Нажмите «Войти в Yandex.Disk» ниже и " +
                            "разрешите доступ в браузере.",
                        style = MfText.bodyMedium,
                        color = Color(palette.primary),
                    )
                }
                Text(
                    "Client Secret вводить не нужно — программе он не требуется.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }

        // ── Зона «Аккаунт» ────────────────────────────────────────────────
        if (authState is SyncAuthState.LoggedIn && SyncSection.STATUS_LINE in sections) {
            FormSection(title = "Аккаунт") {
                Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
                ) {
                    MfGlyph(
                        glyph = MfGlyph.cloudsync,
                        desc = "",
                        size = MfSize.avatarIcon,
                        tint = Color(palette.onSurfaceVariant),
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            authState.accountLabel,
                            style = MfText.titleMedium,
                            color = Color(palette.onSurface),
                        )
                        Text(
                            syncStatusLabel(lastSyncAt),
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
                // Русская ошибка под кнопками (§5.3 «Ошибка»), без сырых исключений.
                // Аудит 14.12 (волна 2): своя плашка → общий MfWarnPlate(ERROR).
                errorLine?.let {
                    MfWarnPlate(it, kind = MfPlateKind.ERROR)
                }
                // Смена аккаунта/Диска (правка 13.12): тот же PKCE-вход поверх старых
                // токенов — победит последний обмен кода («разрешение» нового аккаунта).
                if (SyncSection.RELOGIN_BUTTON in sections) {
                    OutlinedButton(
                        onClick = onLogin,
                        enabled = syncActionsEnabled(busy),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.btnLargeHit),
                    ) { Text(SYNC_RELOGIN_BUTTON) }
                }
                if (SyncSection.LOGOUT_BUTTON in sections) {
                    TextButton(
                        onClick = onLogout,
                        enabled = syncActionsEnabled(busy),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.hitMin),
                    ) {
                        Text(
                            SYNC_LOGOUT_BUTTON,
                            style = MfText.bodyMedium,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
            }
        }

        // ── Зона «Копии на Диске» (авторизован: push/pull) ───────────────
        if (SyncSection.PUSH_BUTTON in sections) {
            FormSection(title = "Копии на Яндекс Диске") {
                Text(
                    SYNC_PULL_DIALOG_BODY_HINT_COPIES,
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
                Button(
                    onClick = onPush,
                    enabled = syncActionsEnabled(busy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) { Text(syncPushLabel(busy)) }
                OutlinedButton(
                    onClick = onConfirmPull,
                    enabled = syncActionsEnabled(busy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) { Text(SYNC_PULL_BUTTON) }
                // Статус последней операции (по-русски; тот же приём, что BackupScreen).
                statusMessage?.let {
                    Text(it, style = MfText.bodyMedium, color = Color(palette.onSurface))
                }
            }
        }

        // ── Зона «Вход» (не авторизован / не настроен) ────────────────────
        if (SyncSection.LOGIN_BUTTON in sections) {
            FormSection(title = "Вход в Yandex.Disk") {
                Text(
                    if (authState == SyncAuthState.NotLoggedIn) {
                        SYNC_NOT_LOGGED_IN_LINE
                    } else {
                        SYNC_NO_ENCRYPTION_LINE
                    },
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
                Button(
                    onClick = onLogin,
                    enabled = syncLoginEnabled(authState, busy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) { Text(SYNC_LOGIN_BUTTON) }
                // Fallback S-14: подсказка про ручной токен + ссылка на страницу
                // создания OAuth-приложения (паттерн ссылки palette.link из AboutScreen;
                // clip+clickable — как в SettingsScreen). Открытие URL — прецедент
                // MainScreen (Intent ACTION_VIEW через LocalContext).
                Text(
                    SYNC_TOKEN_MANUAL_HINT,
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
                val context = LocalContext.current
                var tokenLinkError by rememberSaveable { mutableStateOf(false) }
                Text(
                    SYNC_TOKEN_LINK_TEXT,
                    style = MfText.labelLarge,
                    color = Color(palette.link),
                    modifier = Modifier
                        .clip(MfRadius.shapeMd)
                        .clickable {
                            tokenLinkError = try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(SYNC_TOKEN_PAGE_URL)),
                                )
                                false
                            } catch (_: ActivityNotFoundException) {
                                true
                            }
                        }
                        .heightIn(min = MfSize.chipHit),
                )
                if (tokenLinkError) {
                    Text(
                        SYNC_TOKEN_LINK_UNAVAILABLE,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                // Русская ошибка и статус в неавторизованных состояниях
                // (аудит 14.12, волна 2: своя плашка → общий MfWarnPlate(ERROR)).
                errorLine?.let {
                    MfWarnPlate(it, kind = MfPlateKind.ERROR)
                }
                statusMessage?.let {
                    Text(it, style = MfText.bodyMedium, color = Color(palette.onSurfaceVariant))
                }
            }
        }

        // ── Зона «Ручной код» (fallback R2/S-14: WaitingCode или перевход) ─
        if (SyncSection.MANUAL_CODE in sections) {
            FormSection(title = "Код подтверждения") {
                OutlinedTextField(
                    value = manualCode,
                    onValueChange = { manualCode = it },
                    label = { Text(SYNC_CODE_FIELD_LABEL) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.hitMin),
                )
                OutlinedButton(
                    onClick = { onManualCode(manualCode.trim()) },
                    enabled = syncManualCodeEnabled(manualCode, busy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) { Text(SYNC_CHECK_CODE_BUTTON) }
                if (SyncSection.CANCEL_BUTTON in sections) {
                    TextButton(
                        onClick = onCancelLogin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.hitMin),
                    ) {
                        Text(
                            SYNC_CANCEL_BUTTON,
                            style = MfText.bodyMedium,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
            }
        }

        // ── Зона «Готовый токен» (правка владельца 19.12 — главный путь) ────
        // Инструкция на экране; поле + «Проверить и подключить» (боевая
        // проверка GET папки приложения — verify_token Яндекса мёртв).
        if (SyncSection.TOKEN_PASTE in sections && onApplyToken != null) {
            FormSection(title = SYNC_TOKEN_HOWTO_TITLE) {
                SYNC_TOKEN_HOWTO_STEPS.forEach { step ->
                    Text(
                        step,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                var tokenInput by rememberSaveable { mutableStateOf("") }
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it.filter { c -> !c.isWhitespace() } },
                    label = { Text(SYNC_TOKEN_FIELD_LABEL) },
                    singleLine = true,
                    enabled = !busy,
                    placeholder = { Text("30-40 символов после access_token=") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.inputHit),
                )
                Button(
                    onClick = { onApplyToken(tokenInput.trim()) },
                    // Реальный access_token Яндекса — 30+ символов; короче —
                    // точно неполный ввод.
                    enabled = !busy && tokenInput.trim().length >= 20,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) { Text(SYNC_APPLY_TOKEN_BUTTON) }
            }
        }

        // Вводная R10 («без шифрования») и в авторизованном виде — под всеми зонами
        // (аудит 14.12, волна 2: голая подпись → плашка WARN).
        if (authState is SyncAuthState.LoggedIn) {
            MfWarnPlate(SYNC_NO_ENCRYPTION_LINE)
        }
    }

    // Диалог подтверждения pull (S-7/§5.5): заголовок/тело/warn + 2 кнопки.
    if (SyncSection.PULL_DIALOG in sections && pullPlan != null) {
        AlertDialog(
            onDismissRequest = onDismissPull,
            title = { Text(SYNC_PULL_DIALOG_TITLE, style = MfText.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                    Text(
                        syncPullDialogBody(pullPlan),
                        style = MfText.bodyMedium,
                    )
                    pullPlan.localLabel?.let {
                        Text(
                            "Ваши последние выгрузки: $it",
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                    syncPullDialogWarn(pullPlan)?.let { MfWarnPlate(it) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onPullConfirmed(pullPlan.remoteExportedAtLabel) },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text(SYNC_PULL_CONFIRM_BUTTON) }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissPull,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text(SYNC_PULL_DISMISS_BUTTON) }
            },
        )
    }
}

