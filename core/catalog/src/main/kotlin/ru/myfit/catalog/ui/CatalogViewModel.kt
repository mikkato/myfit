package ru.myfit.catalog.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.myfit.catalog.CatalogRepository
import ru.myfit.catalog.GtinNormalizer
import ru.myfit.catalog.MissQueue
import ru.myfit.catalog.OffRateLimited
import ru.myfit.catalog.RecentProducts
import ru.myfit.catalog.UserProductsRepo
import ru.myfit.model.MealType
import ru.myfit.model.Product
import ru.myfit.nutrition.DiaryRepository
import java.io.IOException

/**
 * Состояние каскада подбора (ТЗ §5.3): держит выдачу, MISS-счётчик подряд и
 * счётчик сессии «+N». Сетевые вызовы выполняет [scope]-коррутина вызывающего
 * на IO-диспетчере; экран дергаетsuspend-методы и читает поля как snapshot-стейт.
 */
@Stable
class CatalogViewModel(
    private val catalog: CatalogRepository,
    private val missQueue: MissQueue,
    private val userProducts: UserProductsRepo,
    private val diary: DiaryRepository,
    // Недавние продукты из дневника (поправки владельца 17.12): топ-10 под
    // строкой поиска при пустом вводе и участник автодополнения. null — слой
    // выключен (хост-тесты без БД дневника).
    private val recent: RecentProducts? = null,
) {
    var query by mutableStateOf("")
        private set
    var results by mutableStateOf<List<Product>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    var missCode by mutableStateOf<String?>(null)
        private set
    var offline by mutableStateOf(false)
        private set
    var rateLimited by mutableStateOf(false)
        private set
    var consecutiveMisses by mutableIntStateOf(0)
        private set
    var sessionAdded by mutableIntStateOf(0)
        private set
    /** Товар, открытый в карточке граммовки (null — карточка закрыта). */
    var cardProduct by mutableStateOf<Product?>(null)
        private set
    /**
     * Название по коду из name-only справочника (barcode-list.ru) — третья
     * ступень каскада 19.12. Заполняется только когда КБЖУ-источники код не
     * знают и сеть жива; подставляется в ручную форму (КБЖУ пользователь
     * дописывает сам — выдуманное БЖУ не записываем).
     */
    var missNameHint by mutableStateOf<String?>(null)
        private set

    /** Последний код, по которому уже ходили в каскад (защита от повторного
     *  сетевого MISS, когда debounce-поиск догоняет ручной/скан-поиск). */
    private var lastCodeLookup: String? = null

    /** Ввод поля поиска (метод, не сеттер — JVM-коллизии с [query] нет). */
    fun onQueryChange(q: String) {
        query = q
        // Ввод кода сбрасывает прежнюю MISS-плашку, выдача пересобирается на Искать.
        missCode = null
        rateLimited = false
        missNameHint = null
        lastCodeLookup = null
    }

    /**
     * Поиск: цифры → нормализация + каскад по коду; текст → локальный каскад
     * (база FTS → user_products), затем дозаполнение недавними из дневника
     * (поправки 17.12: «ранее введённые» — второй слой подсказок). Пустой
     * ввод → топ-10 недавних (быстрый выбор под строкой поиска).
     */
    suspend fun search() {
        val q = query.trim()
        if (q.isEmpty()) {
            results = recentsFor("")
            missCode = null
            return
        }
        busy = true
        offline = false
        rateLimited = false
        try {
            val digits = q.filter { it.isDigit() }
            val looksLikeCode = digits.length >= 8 && digits == q.replace(" ", "")
            if (looksLikeCode) {
                // Повторный проход по тому же коду (поле не менялось, а
                // автопоиск по debounce догнал ручной/скан-поиск) — не двойной
                // сетевой MISS, а тихий no-op.
                if (lastCodeLookup == digits) return
                val norm = GtinNormalizer.normalize(digits)
                lastCodeLookup = digits
                if (norm == null) {
                    missCode = digits
                    consecutiveMisses++
                    results = emptyList()
                } else {
                    val found = lookupQuiet(norm.code, digits)
                    results = listOfNotNull(found)
                    if (found == null) {
                        missCode = norm.code
                        consecutiveMisses++
                        fillNameHint(norm.code)
                    } else consecutiveMisses = 0
                }
            } else {
                val local = runCatching { catalog.searchLocal(q) }.getOrDefault(emptyList())
                // Недавние поверх базы: свои (по имени) дописываем, уже
                // присутствующие в выдаке не дублируем (ключ — ref/имя).
                val recentRows = recentsFor(q).filter { r ->
                    local.none { it.name.equals(r.name, ignoreCase = true) ||
                        (it.gtin != null && it.gtin == r.gtin) }
                }
                results = local + recentRows
                missCode = null
            }
        } finally {
            busy = false
        }
    }

    /** Топ-N недавних с фильтром по вводу; слой выключен — пусто. */
    private fun recentsFor(q: String): List<Product> =
        recent?.let { r -> runCatching { r.top(q) }.getOrDefault(emptyList()) }
            ?: emptyList()

    /** Декод со сканера: нормализация → каскад → карточка либо MISS. */
    suspend fun onDecoded(raw: String): DecodedOutcome {
        query = raw
        val norm = GtinNormalizer.normalize(raw)
        offline = false
        rateLimited = false
        if (norm == null) {
            missCode = raw.filter { it.isDigit() }.ifBlank { raw }
            consecutiveMisses++
            return DecodedOutcome.Miss(missCode!!, checksumOk = false)
        }
        busy = true
        try {
            val found = lookupQuiet(norm.code, raw)
            return if (found == null) {
                missCode = norm.code
                consecutiveMisses++
                fillNameHint(norm.code)
                DecodedOutcome.Miss(norm.code, norm.checksumOk)
            } else {
                consecutiveMisses = 0
                missNameHint = null
                cardProduct = found
                DecodedOutcome.Found(found)
            }
        } finally {
            busy = false
        }
    }

    fun openCard(p: Product) {
        cardProduct = p
        missCode = null
    }

    fun closeCard() { cardProduct = null }

    /** Добавление в дневник (batch_id NULL — батч-отмена «Сессия: +N» сделана флагом NULL). */
    fun addToDiary(p: Product, grams: Int, meal: MealType, day: String): Boolean {
        if (grams <= 0) return false
        val scaled = p.nutriments.forGrams(grams.toDouble())
        diary.add(
            ru.myfit.model.FoodEntry(
                day = day,
                mealType = meal,
                productRef = catalog.refFor(p),
                productName = p.name,
                grams = grams.toDouble(),
                kcal = scaled.kcal,
                proteinG = scaled.proteinG,
                fatG = scaled.fatG,
                carbG = scaled.carbG,
                createdAt = System.currentTimeMillis(),
            )
        )
        sessionAdded++
        cardProduct = null
        return true
    }

    /** «Заполнить позже» после 3 MISS (ТЗ §4.14). */
    fun fillLater() {
        val code = missCode ?: return
        missQueue.enqueue(code)
        missCode = null
        consecutiveMisses = 0
    }

    /** Ручная карточка «Вручную» из MISS-оффера. */
    fun createManual(
        name: String, kcal: Double, protein: Double, fat: Double, carb: Double,
    ): Boolean {
        if (name.isBlank() || kcal <= 0.0) return false
        val id = userProducts.create(
            name = name.trim(), kcal100g = kcal,
            protein100g = protein, fat100g = fat, carb100g = carb,
            gtin = digitsOrNull(query),
        )
        missCode = null
        consecutiveMisses = 0
        results = listOfNotNull(results.find { it.gtin == digitsOrNull(query) }) + results
        // Перечитаем каскадом: usr-запись попадёт через user_products по коду.
        if (digitsOrNull(query) != null) {
            val p = catalog.searchLocal(name.trim()).firstOrNull { it.name == name.trim() }
            if (p != null) cardProduct = p.copy(id = id)
        }
        return true
    }

    private fun digitsOrNull(s: String): String? =
        s.trim().takeIf { it.isNotBlank() && it.all { ch -> ch.isDigit() } && it.length >= 8 }

    private suspend fun lookupQuiet(code: String, raw: String): Product? =
        try {
            catalog.lookupCode(code, raw)
        } catch (_: OffRateLimited) {
            rateLimited = true
            null
        } catch (_: IOException) {
            offline = true
            null
        } catch (_: Exception) {
            offline = true
            null
        }

    /**
     * Ступень 3 (правка 19.12): после MISS в КБЖУ-источниках при живой сети
     * ищем название в barcode-list.ru. Только подсказка в ручную форму —
     * товар без калорийности не создаём.
     */
    private fun fillNameHint(code: String) {
        missNameHint = if (offline || rateLimited) null
        else runCatching { catalog.nameOnlyByCode(code) }.getOrNull()
    }

    sealed interface DecodedOutcome {
        data class Found(val product: Product) : DecodedOutcome
        data class Miss(val code: String, val checksumOk: Boolean) : DecodedOutcome
    }
}
