package ru.myfit.nutrition.local

/**
 * Локальный «аналог по КБЖУ» (требование владельца: ядро НЕ зависит от
 * ВкусВилл и работает офлайн на OFF-дампе + user_products). Движок чистый:
 * без сети, без репозиториев, без import'ов feature/diary — родитель маппит
 * `CatalogRepository.searchLocal` / `UserProductsRepository.list` в
 * [LocalCandidate] (4 строки через GapCandidates), UI (AnalogsSheet) получает
 * [LocalAnalog] через feature/diary/LocalAnalogsMapper.kt.
 */

/** Кандидат из локальных источников, КБЖУ на 100 г. */
data class LocalCandidate(
    val id: String,
    val name: String,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double = 0.0,
    val carb100g: Double = 0.0,
    /** Источник строки: "dump" | "usr" | "off" (для плашки происхождения в UI). */
    val source: String = "dump",
)

/** «Эталон», для которого ищем аналог (КБЖУ на 100 г). */
data class AnalogReference(
    val name: String,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double = 0.0,
    val carb100g: Double = 0.0,
)

/** Цель подбора: «меньше ккал» или «больше белка» (два режима, ТЗ §6.3 VK-2). */
enum class AnalogGoal {
    KCAL_LOWER,
    PROTEIN_HIGHER,
}

/**
 * Метка аналога — своя чистая разметка, копия семантики
 * `ru.myfit.diary.analogDelta` (diary импортировать нельзя; стабильность
 * закрепляет AnalogsDeltaTest + LocalAnalogEngineTest).
 */
enum class AnalogBadge {
    /** Белок строго больше и ккал не больше. */
    MoreProtein,

    /** Ккал строго меньше и белок не меньше. */
    FewerKcal,

    /** Неопределено/частичное улучшение — метку не показываем. */
    Neutral,
}

/** Текст метки (только русские строки, без эмодзи; те же строки, что labelRu в diary). */
fun AnalogBadge.labelRu(): String = when (this) {
    AnalogBadge.MoreProtein -> "больше белка"
    AnalogBadge.FewerKcal -> "меньше ккал"
    AnalogBadge.Neutral -> ""
}

/** Итог по одному кандидату: сама строка + метка + дельты относительно эталона. */
data class LocalAnalog(
    val candidate: LocalCandidate,
    val badge: AnalogBadge,
    /** [AnalogReference.kcal100g] − [LocalCandidate.kcal100g] (положительная = меньше ккал). */
    val deltaKcal: Double,
    /** [LocalCandidate.protein100g] − [AnalogReference.protein100g] (положительная = больше белка). */
    val deltaProtein: Double,
)

/**
 * Чистый движок «аналог по КБЖУ» на локальных данных:
 *  1) фильтр «съедобности» — тот же класс продукта по простейшей эвристике
 *     слов имени (без ML): любое слово эталона и любое слово кандидата
 *     совпадают целиком либо имеют общий префикс ≥ [MIN_CLASS_PREFIX] букв
 *     (творог↔творожок, огурец↔огурчики); кандидат с тем же полным именем,
 *     что эталон, отбрасывается (это он сам);
 *  2) цель: [AnalogGoal.KCAL_LOWER] — только строго меньше ккал, ранжирование
 *     по убыванию выигрыша |Δккал|; [AnalogGoal.PROTEIN_HIGHER] — только
 *     строго больше белка, по убыванию Δprotein;
 *  3) tie-break — имя без учёта регистра (А→Я): полный детерминизм, без
 *     рандома и без зависимости от порядка входа;
 *  4) топ-[MAX_ANALOGS]. Метка [AnalogBadge] считается по канону styleDelta.
 */
object LocalAnalogEngine {

    /** Топ-5 аналогов (столько же, сколько показываем в sheet без скролла). */
    const val MAX_ANALOGS = 5

    /** Минимум общих букв начала слова для «тот же класс продукта». */
    const val MIN_CLASS_PREFIX = 4

    fun find(
        reference: AnalogReference,
        candidates: List<LocalCandidate>,
        goal: AnalogGoal,
    ): List<LocalAnalog> {
        val refName = reference.name.lowercase().trim()
        if (refName.isEmpty()) return emptyList()
        val rank: (LocalAnalog) -> Double = when (goal) {
            AnalogGoal.KCAL_LOWER -> { it: LocalAnalog -> it.deltaKcal }
            AnalogGoal.PROTEIN_HIGHER -> { it: LocalAnalog -> it.deltaProtein }
        }
        return candidates.asSequence()
            .filter { it.name.lowercase().trim() != refName }
            .filter { sameProductClass(reference.name, it.name) }
            .map { cand ->
                LocalAnalog(
                    candidate = cand,
                    badge = badgeOf(reference, cand),
                    deltaKcal = reference.kcal100g - cand.kcal100g,
                    deltaProtein = cand.protein100g - reference.protein100g,
                )
            }
            .filter { rank(it) > 0.0 }
            .sortedWith(
                compareByDescending<LocalAnalog> { rank(it) }
                    .thenBy { it.candidate.name.lowercase() },
            )
            .take(MAX_ANALOGS)
            .toList()
    }

    /** Метка по канону AnalogsSheet.styleDelta: см. [AnalogBadge]. */
    fun badgeOf(reference: AnalogReference, candidate: LocalCandidate): AnalogBadge = when {
        candidate.protein100g > reference.protein100g &&
            candidate.kcal100g <= reference.kcal100g -> AnalogBadge.MoreProtein
        candidate.kcal100g < reference.kcal100g &&
            candidate.protein100g >= reference.protein100g -> AnalogBadge.FewerKcal
        else -> AnalogBadge.Neutral
    }

    /**
     * Эвристика «тот же класс продукта»: слова имени (последовательности
     * букв, кириллица/латиница — всё через [Char.isLetter], без \b-регекспов —
     * грабля кириллицы). Совпадение = равные слова ИЛИ общий префикс
     * ≥ [MIN_CLASS_PREFIX] при обоих словах длиннее префикса-порога.
     * Пустые слова с обеих сторон — false (нечем сравнивать честно).
     */
    fun sameProductClass(referenceName: String, candidateName: String): Boolean {
        val refWords = words(referenceName)
        val candWords = words(candidateName)
        if (refWords.isEmpty() || candWords.isEmpty()) return false
        return refWords.any { refWord -> candWords.any { candWord -> wordsMatch(refWord, candWord) } }
    }

    private fun wordsMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < MIN_CLASS_PREFIX || b.length < MIN_CLASS_PREFIX) return false
        return commonPrefixLength(a, b) >= MIN_CLASS_PREFIX
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        val limit = minOf(a.length, b.length)
        var i = 0
        while (i < limit && a[i] == b[i]) i++
        return i
    }

    /** Слова имени: только буквы, нижний регистр; цифры/пунктуация — разделители. */
    private fun words(name: String): List<String> =
        buildList {
            val sb = StringBuilder()
            for (ch in name.lowercase()) {
                if (ch.isLetter()) sb.append(ch)
                else if (sb.isNotEmpty()) {
                    add(sb.toString())
                    sb.setLength(0)
                }
            }
            if (sb.isNotEmpty()) add(sb.toString())
        }
}
