package ru.myfit.health.huawei

/**
 * Константы личного облачного протокола Huawei Health (реверс APK + живой спайк
 * ~/hw-re/spike, декабрь 2026). Хосты/пути/коды — из com.huawei.health и
 * проверены запросами к RU-группе аккаунта (siteID 8).
 */
object HuaweiConst {
    /** Один хост данных на GRS-группу стран; RU — первый (проверен живьём). */
    val APP_HOSTS = listOf(
        "https://sportdata-drru.things.dbankcloud.ru",
        "https://sportdata-dre.things.dbankcloud.com",
        "https://sportdata-dra.things.dbankcloud.com",
    )

    /** Выдача/ротация токенов — отдельный контроллер (key domainHealthCloudCommon). */
    val SESSION_HOSTS = listOf(
        "https://healthcommon-drru.things.dbankcloud.ru",
        "https://healthcommon-dre.things.dbankcloud.com",
    )

    const val OAUTH_AUTHORIZE = "https://oauth-login.cloud.huawei.com/oauth2/v3/authorize"
    const val OBTAIN_PATH = "/commonAbility/userAccessToken/obtain"
    const val REFRESH_PATH = "/commonAbility/userAccessToken/refresh"

    /** HMS_APPLICATION_ID приложения Huawei Health (число; код с чужим appId отклоняется). */
    const val HMS_APP_ID = "10414141"

    /** appId в теле data-запросов — пакет приложения (не число). */
    const val APP_ID = "com.huawei.health"
    const val TOKEN_TYPE = 2
    const val APP_VERSION = "and_health_16.1.6.320"

    /** refresh-токен живёт 180 суток (ThirdLoginDataStorageUtil). */
    const val REFRESH_TTL_MS = 180L * 24 * 3600 * 1000

    /** access ротируем за 2 минуты до истечения (живёт десятки минут). */
    const val TOKEN_SLACK_MS = 120_000L

    /** Единственный зарегистрированный redirect для этого клиента. */
    const val REDIRECT_URI = "hms://redirect_url"
    const val SCOPES =
        "https://www.huawei.com/auth/account/base.profile " +
            "https://www.huawei.com/healthkit/step.both " +
            "https://www.huawei.com/healthkit/activityrecord.both"

    const val PATH_SPORTS_STAT = "/dataQuery/sport/v2/getSportsStat"
    const val PATH_HEALTH_STAT = "/dataQuery/health/getHealthStat"
    const val PATH_HEALTH_DATA = "/dataQuery/health/getHealthData"
    const val PATH_BIND_DEVICES = "/profile/device/getBindDevice"

    /** getHealthStat types: пульс / сон / стресс / интенсивность. */
    val HEALTH_TYPES = listOf(7, 9, 11, 12)

    /** getHealthData type 8 — измерения весов (WEIGHT_BODYFAT_BROAD). */
    const val WEIGHT_TYPE = 8

    /** *ByTime/getHealthData отвечают 1001 на окно шире 10 дней. */
    const val WINDOW_DAYS = 10

    /** Пару ротировало приложение — ротируем и повторяем один раз. */
    val AUTH_FAILED_CODES = setOf(1002, 1004)
    const val BAD_HUID_CODE = 20010004

    /** Только свежий вход в браузере лечит эти коды. */
    val FATAL_CODES = setOf(20020003L, 20020001L, BAD_HUID_CODE.toLong(), 1002L, 1004L, 1005L)
}
