package ru.myfit.data

/**
 * Схема V01 (ТЗ §4.1–4.13). Все DDL идемпотентны (CREATE ... IF NOT EXISTS),
 * один и тот же список исполняют MyFitDb.onCreate/onUpgrade и host-тесты на
 * sqlite-jdbc (паттерн MyAssist: RagMigrationV10Test). FTS4 — не FTS5
 * (запрет прецедентом MyAssist v11).
 */
object MyFitSchemaV01 {

    val statements: List<String> = listOf(

        // ── §4.1 products — кэш справочных товаров (OFF/дампы/ВВ) ─────────────
        """
        CREATE TABLE IF NOT EXISTS products (
            id            INTEGER PRIMARY KEY AUTOINCREMENT,
            gtin          TEXT UNIQUE,
            source        TEXT NOT NULL CHECK (source IN ('dump','off','vv')),
            external_id   TEXT,
            name          TEXT NOT NULL,
            brand         TEXT,
            kcal_100g     REAL NOT NULL,
            protein_100g  REAL,
            fat_100g      REAL,
            carb_100g     REAL,
            sugars_100g   REAL,
            sat_fat_100g  REAL,
            nutrition_per TEXT NOT NULL DEFAULT '100g',
            serving_g     REAL,
            nutriscore    TEXT,
            image_url     TEXT,
            source_updated_t INTEGER,
            fetched_at    INTEGER NOT NULL,
            -- V5 (17.12): каноническая категория ProductCategories.KEYS (seed/DumpImporter).
            -- В CREATE обязательно — onCreate не выполняет ALTER из onUpgrade; ALTER-ветка
            -- oldVersion<5 в MyFitDb добирает колонку у существующих баз.
            category      TEXT
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_products_source ON products(source, external_id)",

        // FTS4 поверх products (прецедент MyAssist: FTS4, не FTS5) + триггеры синхронизации.
        // NB: канонические FTS4-команды ('delete', …) в этой сборке sqlite-jdbc 3.41.2 падают
        // с SQLITE_ERROR (проверено живым прогоном, и на python-3.53 тоже) — синхронизация
        // делает DELETE FROM products_fts WHERE docid=… (паттерн donor NotesSchemaV15).
        // Для external-content таблицы обычные DELETE/INSERT в AFTER-триггере видят уже
        // удалённую/подменённую строку content-таблицы, поэтому ad/au — BEFORE: значения
        // old.* и content-строка ещё читаемы. INSERT-триггер остаётся AFTER.
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS products_fts USING fts4(
            name,
            brand,
            content='products',
            notindexed=brand
        )
        """.trimIndent(),
        """
        CREATE TRIGGER IF NOT EXISTS products_fts_ai AFTER INSERT ON products BEGIN
            INSERT INTO products_fts(docid, name, brand)
            VALUES (new.id, new.name, COALESCE(new.brand, ''));
        END
        """.trimIndent(),
        """
        CREATE TRIGGER IF NOT EXISTS products_fts_ad BEFORE DELETE ON products BEGIN
            DELETE FROM products_fts WHERE docid = old.id;
        END
        """.trimIndent(),
        """
        CREATE TRIGGER IF NOT EXISTS products_fts_au BEFORE UPDATE ON products BEGIN
            DELETE FROM products_fts WHERE docid = old.id;
            INSERT INTO products_fts(docid, name, brand)
            VALUES (new.id, new.name, COALESCE(new.brand, ''));
        END
        """.trimIndent(),

        // ── §4.2 user_products — пользовательские товары (ODbL-изоляция) ──────
        """
        CREATE TABLE IF NOT EXISTS user_products (
            id              INTEGER PRIMARY KEY AUTOINCREMENT,
            gtin            TEXT,
            name            TEXT NOT NULL,
            brand           TEXT,
            kcal_100g       REAL NOT NULL,
            protein_100g    REAL,
            fat_100g        REAL,
            carb_100g       REAL,
            sugars_100g     REAL,
            sat_fat_100g    REAL,
            nutrition_per   TEXT NOT NULL DEFAULT '100g',
            serving_g       REAL,
            off_push_status TEXT,
            portion_unit    TEXT,
            portion_g       REAL,
            created_at      INTEGER NOT NULL,
            updated_at      INTEGER NOT NULL
        )
        """.trimIndent(),
        // Частичный индекс: UNIQUE только для непустых gtin.
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_user_products_gtin ON user_products(gtin) WHERE gtin IS NOT NULL",

        // ── §4.3 product_sources — привязка товара к нескольким источникам ────
        """
        CREATE TABLE IF NOT EXISTS product_sources (
            id           INTEGER PRIMARY KEY AUTOINCREMENT,
            product_ref  TEXT NOT NULL,
            source       TEXT NOT NULL,
            external_id  TEXT NOT NULL,
            raw_json     TEXT,
            fetched_at   INTEGER NOT NULL,
            UNIQUE(source, external_id)
        )
        """.trimIndent(),

        // ── §4.4 off_cache — HTTP-кэш ответов OFF (TTL 30 дней) ───────────────
        """
        CREATE TABLE IF NOT EXISTS off_cache (
            code             TEXT PRIMARY KEY,
            json             TEXT NOT NULL,
            fetched_at       INTEGER NOT NULL,
            last_modified_t  INTEGER,
            hit_count        INTEGER DEFAULT 0
        )
        """.trimIndent(),

        // ── §4.5 food_entries — дневник ────────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS food_entries (
            id                INTEGER PRIMARY KEY AUTOINCREMENT,
            day               TEXT NOT NULL,
            meal_type         TEXT NOT NULL CHECK (meal_type IN ('breakfast','lunch','dinner','snack')),
            product_ref       TEXT NOT NULL,
            product_name      TEXT NOT NULL,
            grams             REAL NOT NULL CHECK (grams > 0),
            kcal              REAL NOT NULL,
            protein_g         REAL NOT NULL,
            fat_g             REAL NOT NULL,
            carb_g            REAL NOT NULL,
            per_100g_snapshot INTEGER NOT NULL,
            created_at        INTEGER NOT NULL,
            deleted_at        INTEGER,
            batch_id          TEXT
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_entries_day ON food_entries(day, meal_type)",
        "CREATE INDEX IF NOT EXISTS idx_entries_product ON food_entries(product_ref)",
        // §5.3.5: групповой undo («повторить вчерашний приём» — одна группа batch_id).
        "CREATE INDEX IF NOT EXISTS idx_entries_batch ON food_entries(batch_id)",

        // ── §4.6 steps_daily ───────────────────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS steps_daily (
            day          TEXT PRIMARY KEY,
            source       TEXT NOT NULL CHECK (source IN ('hc','sensor','zip','manual')),
            steps        INTEGER NOT NULL CHECK (steps >= 0),
            distance_m   REAL,
            active_kcal  REAL,
            updated_at   INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.7 weight_log ────────────────────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS weight_log (
            id         INTEGER PRIMARY KEY AUTOINCREMENT,
            day        TEXT NOT NULL,
            weight_kg  REAL NOT NULL CHECK (weight_kg BETWEEN 20 AND 400),
            source     TEXT NOT NULL CHECK (source IN ('manual','hc','zip')),
            created_at INTEGER NOT NULL,
            UNIQUE(day, source)
        )
        """.trimIndent(),

        // ── §4.7b body_photos — визуальная оценка (v1.1 cut-лист: face/окружности/сома-тип вырезаны)
        // V01 финален (приложение не релизилось): финальный вариант CREATE прямо
        // здесь, никаких DROP/migration в V01 нет.
        """
        CREATE TABLE IF NOT EXISTS body_photos (
            id               INTEGER PRIMARY KEY AUTOINCREMENT,
            kind             TEXT NOT NULL CHECK (kind IN ('front','back')),
            photo_path       TEXT NOT NULL,
            taken_at         INTEGER NOT NULL,
            assess_json      TEXT,
            assessed_model   TEXT,
            est_body_fat_pct REAL,
            est_bmi_class    TEXT,
            prompt_ver       TEXT,
            confidence       REAL,
            applied_at       INTEGER,
            applied_fields   TEXT,
            UNIQUE(kind, taken_at)
        )
        """.trimIndent(),

        // ── §4.8 profiles (синглтон id=1) ──────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS profiles (
            id                 INTEGER PRIMARY KEY CHECK (id = 1),
            name               TEXT,
            sex                TEXT NOT NULL CHECK (sex IN ('m','f')),
            birth_date         TEXT NOT NULL,
            height_cm          REAL NOT NULL,
            body_fat_pct       REAL,
            bf_source          TEXT NOT NULL DEFAULT 'manual'
                               CHECK (bf_source IN ('manual','photo')),
            goal_weight_kg     REAL,
            neck_cm            REAL,
            waist_cm           REAL,
            hip_cm             REAL,
            activity           TEXT NOT NULL,
            formula            TEXT NOT NULL DEFAULT 'auto'
                               CHECK (formula IN ('auto','msj','hb','katch')),
            goal               TEXT NOT NULL DEFAULT 'maintain',
            kcal_delta_pct     INTEGER NOT NULL DEFAULT 0,
            stride_cm          REAL,
            target_kcal_override INTEGER,
            train_experience   TEXT,
            train_goal         TEXT,
            equipment          TEXT,
            train_days_pref    INTEGER,
            health_notes       TEXT,
            problem_zones      TEXT,
            -- анкета владельца (v1.2, 13.12): все nullable, заполняется пошагово
            activity_type      TEXT
                               CHECK (activity_type IN ('office','on_foot','physical','shift')),
            typical_meals      TEXT,   -- JSON-массив строк
            meal_freq          INTEGER CHECK (meal_freq BETWEEN 2 AND 6),
            snack_habit        TEXT
                               CHECK (snack_habit IN ('none','sweet','salty','mixed')),
            water_cups         INTEGER CHECK (water_cups BETWEEN 0 AND 15),
            sleep_hours        INTEGER CHECK (sleep_hours BETWEEN 0 AND 14),
            alcohol            TEXT
                               CHECK (alcohol IN ('none','occasional','weekly')),
            smoking            TEXT
                               CHECK (smoking IN ('no','yes','quit')),
            diet_style         TEXT
                               CHECK (diet_style IN ('none','vegetarian','vegan','halal','keto','paleo','intermittent_fasting')),
            food_dislikes      TEXT,   -- CSV через запятую
            cooking_style      TEXT
                               CHECK (cooking_style IN ('home','canteen','delivery','mixed')),
            updated_at         INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.8 norms_daily ───────────────────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS norms_daily (
            day         TEXT PRIMARY KEY,
            bmr         REAL NOT NULL,
            kfa         REAL NOT NULL,
            target_kcal REAL NOT NULL,
            protein_g   REAL,
            fat_g       REAL,
            carb_g      REAL
        )
        """.trimIndent(),

        // ── §4.9 mcp_servers ───────────────────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS mcp_servers (
            id                   INTEGER PRIMARY KEY AUTOINCREMENT,
            name                 TEXT NOT NULL,
            url                  TEXT NOT NULL,
            token_cipher         TEXT,
            username             TEXT,
            auth_scheme          TEXT DEFAULT 'bearer',
            protocol_version     TEXT DEFAULT '2025-03-26',
            enabled              INTEGER NOT NULL DEFAULT 1,
            chat_read_tools_only INTEGER NOT NULL DEFAULT 1,
            exposed_to_chat      INTEGER NOT NULL DEFAULT 1,
            tools_cache          TEXT,
            updated_at           INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.10 llm_endpoints ────────────────────────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS llm_endpoints (
            id                INTEGER PRIMARY KEY AUTOINCREMENT,
            base_url          TEXT NOT NULL,
            api_key_cipher    TEXT NOT NULL,
            model             TEXT,
            context_window    INTEGER NOT NULL,
            capabilities_json TEXT,
            temperature       REAL DEFAULT 0.3,
            max_tokens        INTEGER DEFAULT 4096,
            enabled           INTEGER NOT NULL DEFAULT 1,
            last_probe_json   TEXT,
            last_probe_at     INTEGER,
            created_at        INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.11 write_queue — очередь WRITE в OFF ────────────────────────────
        """
        CREATE TABLE IF NOT EXISTS write_queue (
            id           INTEGER PRIMARY KEY AUTOINCREMENT,
            kind         TEXT NOT NULL CHECK (kind IN ('off_create','off_edit','off_image')),
            code         TEXT NOT NULL,
            payload_json TEXT NOT NULL,
            images_dir   TEXT,
            attempts     INTEGER NOT NULL DEFAULT 0,
            next_try_at  INTEGER NOT NULL,
            status       TEXT NOT NULL DEFAULT 'pending',
            last_error   TEXT,
            created_at   INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.12 ai_messages — история чата ассистента ────────────────────────
        """
        CREATE TABLE IF NOT EXISTS ai_messages (
            id         INTEGER PRIMARY KEY AUTOINCREMENT,
            thread_id  INTEGER NOT NULL DEFAULT 1,
            role       TEXT NOT NULL CHECK (role IN ('system','user','assistant','tool')),
            content    TEXT NOT NULL,
            created_at INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.13 step_counter_state — сырьё Tier-0 сенсора ────────────────────
        """
        CREATE TABLE IF NOT EXISTS step_counter_state (
            id              INTEGER PRIMARY KEY CHECK (id = 1),
            last_raw        INTEGER NOT NULL,
            boot_count      INTEGER NOT NULL DEFAULT 0,
            last_day        TEXT NOT NULL,
            last_day_total  INTEGER NOT NULL,
            updated_at      INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── §4.14 scan_miss_queue — очередь незаполненных кодов (v1.1, A-B2) ───
        """
        CREATE TABLE IF NOT EXISTS scan_miss_queue (
            code        TEXT PRIMARY KEY,
            gtin_norm   TEXT,
            scanned_at  INTEGER NOT NULL,
            filled      INTEGER DEFAULT 0
        )
        """.trimIndent(),

        // ── §4.15 mf_reminders — напоминания (v1.1, A-M2; доставка — M4) ───────
        """
        CREATE TABLE IF NOT EXISTS mf_reminders (
            kind        TEXT PRIMARY KEY,
            enabled     INTEGER NOT NULL,
            time_local  TEXT
        )
        """.trimIndent(),

        // ── M4.5 sleep_daily — агрегат сна за сутки (DATA-SOURCES §4.2, read-only HC) ──
        // КОМПОНОВОЧНЫЙ КОНТРАКТ КОЛОНОК (имена заморожены, проверяются
        // SchemaV01Test и репозиториями): day (PK 'YYYY-MM-DD', сутки 04:00),
        // duration_min, deep_min, light_min, rem_min, awake_min — минуты
        // (INTEGER); NULL в deep/light/rem/awake = провайдер не дал стадии
        // (graceful-деградация, ТЗ §2.3), 0 = стадии есть, но их не было.
        // bed_time/wake_time — строки локального времени 'HH:mm' (отход/подъём),
        // NULL = сессий не было. source — provenance ('hc', M4.6 добавит 'zip').
        """
        CREATE TABLE IF NOT EXISTS sleep_daily (
            day          TEXT PRIMARY KEY,
            duration_min INTEGER NOT NULL CHECK (duration_min >= 0),
            deep_min     INTEGER,
            light_min    INTEGER,
            rem_min      INTEGER,
            awake_min    INTEGER,
            bed_time     TEXT,
            wake_time    TEXT,
            source       TEXT NOT NULL
        )
        """.trimIndent(),

        // ── M4.5 vitals_daily — витальные за сутки (DATA-SOURCES §4.2) ────────────────
        // КОНТРАКТ КОЛОНОК: day (PK 'YYYY-MM-DD'), resting_hr (INTEGER, уд/мин,
        // последняя RestingHeartRate за окно), hrv_ms (REAL, средний RMSSD мс),
        // spo2_avg (REAL, %), body_fat_pct (REAL, %, последний BodyFat за окно),
        // vo2max (REAL, мл/кг/мин, последний Vo2Max за окно), height_cm (REAL,
        // последний HeightRecord, snapshot в строку суток), source — provenance
        // ('hc'). Любая NULL = разрешение/записи/провайдер отсутствую → null без
        // исключения (§2.3); пустую строку (все NULL) рефрешер не пишет.
        """
        CREATE TABLE IF NOT EXISTS vitals_daily (
            day           TEXT PRIMARY KEY,
            resting_hr    INTEGER,
            hrv_ms        REAL,
            spo2_avg      REAL,
            body_fat_pct  REAL,
            vo2max        REAL,
            height_cm     REAL,
            source        TEXT NOT NULL
        )
        """.trimIndent(),

        // ── V3 (13.12) water_log — вода за сутки (Дашборд Дневника) ──────────────
        // КОНТРАКТ КОЛОНОК: day (PK 'YYYY-MM-DD'), ml — суммарно миллилитров за
        // сутки (INTEGER >= 0, накопление кнопкой «+250 мл»), updated_at — epoch ms.
        """
        CREATE TABLE IF NOT EXISTS water_log (
            day        TEXT PRIMARY KEY,
            ml         INTEGER NOT NULL DEFAULT 0 CHECK (ml >= 0),
            updated_at INTEGER NOT NULL
        )
        """.trimIndent(),

        // ── V4 (13.12) ai_usage — учёт токенов ИИ (исследование token-budget,
        // codebase-вердикт §7.2). ДDL дословно из вердикта: одна таблица + индекс
        // по period ('YYYY-MM' локальный); rollup-таблица НЕ заведена — вердикт
        // «на объёмах телефона INDEX по period достаточен» (industry §7 rollup
        // осознанно не расширяем — YAGNI-лист).
        """
        CREATE TABLE IF NOT EXISTS ai_usage (
            id                 INTEGER PRIMARY KEY AUTOINCREMENT,
            ts                 INTEGER NOT NULL,
            period             TEXT NOT NULL,
            endpoint_id        INTEGER,
            prompt_tokens      INTEGER NOT NULL DEFAULT 0,
            completion_tokens  INTEGER NOT NULL DEFAULT 0,
            request_bytes      INTEGER NOT NULL DEFAULT 0,
            response_bytes     INTEGER NOT NULL DEFAULT 0,
            prompt_estimated   INTEGER NOT NULL DEFAULT 0,
            completion_estimated INTEGER NOT NULL DEFAULT 0,
            origin             TEXT NOT NULL DEFAULT 'chat',
            created_at         INTEGER NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_ai_usage_period ON ai_usage(period)",

        // ── V5 (17.12) product_extra — продуктовые доп. поля встроенного каталога ──
        // Products расширять ALTER-колонками нельзя (CHECK/ALTER ограничены), поэтому
        // доп. поля живут в таблице-расширении поверх products по gtin.
        // КОНТРАКТ КОЛОНОК: gtin PK → products.gtin, category — категория каталога,
        // gi — гликемический индекс (INTEGER, NULL = неизвестен), contraindications —
        // свободный текст, allergens — CSV через ',' (склейка списка в importer).
        """
        CREATE TABLE IF NOT EXISTS product_extra (
            gtin               TEXT PRIMARY KEY,
            category           TEXT,
            gi                 INTEGER,
            contraindications  TEXT,
            allergens          TEXT
        )
        """.trimIndent(),

        // ── V5 (17.12) recent_products — недавно использованные товары ────────────
        // КОНТРАКТ КОЛОНОК: product_ref PK → products.gtin, name — денормализация
        // под быстрый домашний список, last_used_at — epoch ms, use_count — накопитель.
        """
        CREATE TABLE IF NOT EXISTS recent_products (
            product_ref  TEXT PRIMARY KEY,
            name         TEXT NOT NULL,
            last_used_at INTEGER NOT NULL,
            use_count    INTEGER NOT NULL DEFAULT 1
        )
        """.trimIndent(),
    )
}
