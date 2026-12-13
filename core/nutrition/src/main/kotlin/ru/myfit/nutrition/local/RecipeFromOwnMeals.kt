package ru.myfit.nutrition.local

import ru.myfit.nutrition.MatchableProduct
import ru.myfit.nutrition.RecipeDraft
import ru.myfit.nutrition.RecipeIngredientDraft
import ru.myfit.nutrition.RecipeResolver
import ru.myfit.nutrition.RecipeVerdict

/**
 * Независимые «идеи приёмов пищи» из СВОИХ данных (без сети, без ВкусВилл,
 * без LLM): типичные блюда профиля + частые позиции истории дневника
 * комбинируются в «белковое + гарнир + овощи» по лексической эвристике.
 * Антигаллюцинационный принцип: в идею попадают ТОЛЬКО имена, реально
 * присутствующие во входах (профиль/история), и КБЖУ только из [records];
 * пустые данные → пустой список, еда не выдумывается.
 */

/** Строка истории food_entries: название позиции + сколько раз за 30 дней. */
data class OwnMealStat(
    val name: String,
    val count30d: Int,
)

/** Роль компонента в идее приёма пищи. */
enum class MealRole {
    PROTEIN,
    SIDE,
    VEG,
}

/** Готовая идея: компоненты (реальные имена пользователя) + оценка на порцию. */
data class MealIdea(
    val title: String,
    val items: List<LocalFoodRecord>,
    val roleByItemId: Map<String, MealRole>,
    /** Оценка ккал порции (гейт RecipeResolver прошёл). */
    val portionKcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
    /** Суммарная «частота» компонентов из истории (для ранжирования идей). */
    val popularity: Int,
)

/**
 * Движок идей. Эвристика ролей — маленькие имmutable-наборы подстрок имени
 * (нижний регистр): белковое (мясо/рыба/кисломолочное/яйцо), гарнир
 * (крупа/макарон/картоф/хлеб), овощи/зелень. На пересечении приоритет
 * белковое > гарнир > овощи (творог с «масло» в составе остаётся белковым).
 * Гейт остатка ккал дня — через публичный [RecipeResolver.gate] (подход
 * «сумма ккал ингредиентов на порцию ≤ остаток» переиспользуется, а не
 * копируется). Граммовки компонентов — типовые допущения порции ([PROTEIN_G]/
 * [SIDE_G]/[VEG_G] г), это эвристика размера порции, а не выдуманная еда.
 */
object RecipeFromOwnMeals {

    /** Максимум идей на экран (ТЗ: «до 3 идей»). */
    const val MAX_IDEAS = 3

    /** Типовые граммовки компонентов идеи (эвристика порции). */
    const val PROTEIN_G = 150.0
    const val SIDE_G = 100.0
    const val VEG_G = 100.0

    /** Белковое: мясо/птица/рыба/кисломолочка/яйцо/бобовые (stem'ы имён). */
    val PROTEIN_HINTS: Set<String> = setOf(
        "кур", "индейк", "индюш", "говяд", "свин", "фарш", "котлет",
        "колбас", "ветчин", "бекон", "стейк", "грудк", "печен", "печён",
        "сердц", "кролик",
        "рыб", "лосос", "горбуш", "сёмга", "семга", "скумбр", "треск", "минтай",
        "палтус", "камчат", "краб", "кальмар", "кревет", "шпрот", "паштет",
        "творог", "творож", "йогурт", "кефир", "ряженк", "снежок", "варенец",
        "сыр", "масло сл", "сметан", "молоко", "молочн", "брынз", "моцарел",
        "яйц", "яичн", "омлет", "фасол", "чечев", "нут ", "тофу", "соев",
    )

    /** Гарнир: крупы/макароны/картофель/хлеб (stem'ы имён). */
    val SIDE_HINTS: Set<String> = setOf(
        "греч", "рис", "овсян", "геркулес", "перлов", "пшено", "пшён",
        "булгур", "кускус", "киноа", "макарон", "лапш", "спагетт", "вермишел",
        "картоф", "картош", "хлеб", "гарнир", "каша", "кашу", "гурьев",
        "мюсли", "хлоп", "булгур",
    )

    /** Овощи/зелень/салат (stem'ы имён). */
    val VEG_HINTS: Set<String> = setOf(
        "огурц", "огурец", "помидор", "томат", "капуст", "кабачк", "баклажан",
        "перец", "морков", "свекл", "свёкл", "редис", "репа", "редьк",
        "сельдер", "зелен", "укроп", "петрушк", "лук", "чеснок", "салат",
        "шпинат", "щавел", "броккол", "цветн", "стручк", "горошк", "кукуруз",
        "тыкв", "овощ", "рагу", "свёкл",
    )

    /** Роль имени по эвристике подстрок; null — не опознано (в идею не идёт). */
    fun roleOf(name: String): MealRole? {
        val n = name.lowercase()
        return when {
            PROTEIN_HINTS.any { n.contains(it) } -> MealRole.PROTEIN
            SIDE_HINTS.any { n.contains(it) } -> MealRole.SIDE
            VEG_HINTS.any { n.contains(it) } -> MealRole.VEG
            else -> null
        }
    }

    /**
     * Сборка идей: пул имён = typicalMeals ∪ история; каждому имени сопоставляется
     * запись с КБЖУ из [records] (точное совпадение без учёта регистра); без
     * записи — имя выбывает (КБЖУ выдумывать нельзя). Декартово произведение
     * ролей фильтруется гейтом остатка; ранжирование идей: сумма count30d
     * компонентов ↓, затем имена ↑ (детерминизм).
     */
    fun ideas(
        typicalMeals: List<String>?,
        history: List<OwnMealStat>,
        records: List<LocalFoodRecord>,
        kcalRemainingOfDay: Double,
    ): List<MealIdea> {
        if (kcalRemainingOfDay <= 0.0) return emptyList()
        val byName = LinkedHashMap<String, LocalFoodRecord>()
        records.forEach { byName.putIfAbsent(it.name.lowercase().trim(), it) }
        val countByName = HashMap<String, Int>()
        history.forEach { countByName.merge(it.name.lowercase().trim(), it.count30d) { a, b -> a + b } }

        val pool: List<Pair<MealRole, LocalFoodRecord>> =
            (typicalMeals.orEmpty() + history.map { it.name })
                .map { it.lowercase().trim() }
                .distinct()
                .mapNotNull { key -> byName[key]?.let { key to it } }
                // КБЖУ без ккал неранжируем и не суммируем осмысленно.
                .filter { (_, rec) -> rec.kcal100g > 0.0 }
                // Имена короче MIN_MATCH_LEN RecipeResolver не сматчит — их ккал
                // молча выпало бы из суммы порции: не берём (числа не выдумываем).
                .filter { (_, rec) -> rec.name.trim().length >= RecipeResolver.MIN_MATCH_LEN }
                .mapNotNull { (_, rec) -> roleOf(rec.name)?.let { it to rec } }
                .distinctBy { it.second.name.lowercase().trim() }
                .sortedWith(
                    compareBy<Pair<MealRole, LocalFoodRecord>>({ it.first.ordinal })
                        .thenBy { it.second.name.lowercase().trim() },
                )

        val proteins = pool.filter { it.first == MealRole.PROTEIN }.map { it.second }
        val sides = pool.filter { it.first == MealRole.SIDE }.map { it.second }
        val vegs = pool.filter { it.first == MealRole.VEG }.map { it.second }
        if (proteins.isEmpty() || sides.isEmpty() || vegs.isEmpty()) return emptyList()

        val ideas = buildList {
            for (p in proteins) {
                for (s in sides) {
                    for (v in vegs) {
                        val trio = listOf(p to PROTEIN_G, s to SIDE_G, v to VEG_G)
                        // Гейт на тройке: products = сами компоненты, иначе
                        // RecipeResolver мог бы сматчить ингредиент с похожим
                        // именем из другой строки дампа (первый hit побеждает).
                        val products = trio.map { (rec, _) ->
                            MatchableProduct(ref = rec.id, name = rec.name, kcal100g = rec.kcal100g)
                        }
                        val draft = RecipeDraft(
                            id = 0L,
                            name = ideaTitle(listOf(p, s, v)),
                            ingredients = trio.map { (rec, grams) ->
                                RecipeIngredientDraft(name = rec.name, grams = grams)
                            },
                            kcal100g = null,
                            portions = 1,
                        )
                        // Тот же канон гейта, что «рецепт под остаток дня»:
                        // сумма ккал сматченных ингредиентов на порцию ≤ остаток.
                        val verdict = RecipeResolver.gate(draft, products, kcalRemainingOfDay)
                        if (verdict is RecipeVerdict.Allowed) {
                            // portionKcal — public val из другого файла: без
                            // локальной переменной не шварткастится.
                            val portion = verdict.portionKcal
                            if (portion != null) {
                                add(
                                    MealIdea(
                                        title = draft.name,
                                        items = listOf(p, s, v),
                                        roleByItemId = mapOf(
                                            p.id to MealRole.PROTEIN,
                                            s.id to MealRole.SIDE,
                                            v.id to MealRole.VEG,
                                        ),
                                        portionKcal = portion,
                                        proteinG = weighted(listOf(p, s, v)) { it.protein100g },
                                        fatG = weighted(listOf(p, s, v)) { it.fat100g },
                                        carbG = weighted(listOf(p, s, v)) { it.carb100g },
                                        popularity = listOf(p, s, v).sumOf {
                                            countByName[it.name.lowercase().trim()] ?: 0
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
        return ideas
            .sortedWith(
                compareByDescending<MealIdea> { it.popularity }
                    .thenBy { it.title.lowercase() },
            )
            .take(MAX_IDEAS)
    }

    /** КБЖУ порции: сумма (значение/100 г × граммовки роли). */
    private fun weighted(
        items: List<LocalFoodRecord>,
        per100g: (LocalFoodRecord) -> Double,
    ): Double {
        val grams = listOf(PROTEIN_G, SIDE_G, VEG_G)
        return items.zip(grams).sumOf { (rec, g) -> per100g(rec) * g / 100.0 }
    }

    /** Заголовок идеи — только русский разделитель, имена как у пользователя. */
    private fun ideaTitle(items: List<LocalFoodRecord>): String =
        items.joinToString(" + ") { it.name.trim() }
}
