package ru.myfit.catalog

/**
 * Заглушка M1 (ТЗ §12/M2): здесь появятся CatalogRepository (каскад §5.3),
 * OffRepository (v2 read + fields=, TTL-кэш off_cache), GtinNormalizer,
 * WriteQueue, DumpImporter. Модуль включён в каркас, чтобы граф зависимостей
 * был заморожен с M1.
 */
object CatalogPlaceholder {
    const val MILESTONE = "M2"
}
