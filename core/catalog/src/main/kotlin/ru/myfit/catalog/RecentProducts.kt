package ru.myfit.catalog

import ru.myfit.model.Nutriments
import ru.myfit.model.Product
import ru.myfit.nutrition.SqlGateway

/**
 * Недавние продукты для поиска (поправки владельца 17.12: «под строкой —
 * список 10 ранее введённых продуктов для быстрого выбора»). Источник —
 * дневник (food_entries): группировка по product_ref, последние 10 по
 * последней дате использования. Никаких новых таблиц и записи в путь
 * добавления не требуется: история видна сразу, включая записи прошлых версий.
 * КБЖУ на 100 г восстанавливаются из снапшота записи (per_100g_snapshot).
 */
class RecentProducts(private val gateway: SqlGateway) {

    /** Топ-N недавних; [query] непустой — только те, чьё имя содержит ввод. */
    fun top(query: String = "", limit: Int = 10): List<Product> {
        val q = query.trim()
        val like = "%${q.replace("%", "").replace("_", "")}%"
        val rows = if (q.isEmpty()) {
            gateway.query(
                """
                SELECT product_ref, product_name,
                       SUM(kcal), SUM(protein_g), SUM(fat_g), SUM(carb_g), SUM(grams),
                       MAX(created_at)
                FROM food_entries
                WHERE deleted_at IS NULL
                GROUP BY product_ref, product_name
                ORDER BY MAX(created_at) DESC
                LIMIT ?
                """.trimIndent(),
                listOf(limit),
            )
        } else {
            gateway.query(
                """
                SELECT product_ref, product_name,
                       SUM(kcal), SUM(protein_g), SUM(fat_g), SUM(carb_g), SUM(grams),
                       MAX(created_at)
                FROM food_entries
                WHERE deleted_at IS NULL AND product_name LIKE ?
                GROUP BY product_ref, product_name
                ORDER BY MAX(created_at) DESC
                LIMIT ?
                """.trimIndent(),
                listOf(like, limit),
            )
        }
        return rows.map { row ->
            val ref = row[0] as String
            val grams = (row[6] as Number).toDouble()
            val base = (row[7] as Number).toLong()
            val scale = if (grams > 0.0) 100.0 / grams else 0.0
            Product(
                id = null,
                gtin = ref.substringAfter(':', "").takeIf {
                    ref.substringBefore(':') != "usr" && it.isNotEmpty()
                },
                source = ref.substringBefore(':'),
                externalId = ref.substringAfter(':', ref),
                name = row[1] as String,
                nutriments = Nutriments(
                    kcal100g = (row[2] as Number).toDouble() * scale,
                    protein100g = (row[3] as Number).toDouble() * scale,
                    fat100g = (row[4] as Number).toDouble() * scale,
                    carb100g = (row[5] as Number).toDouble() * scale,
                ),
                fetchedAt = base,
            )
        }
    }
}
