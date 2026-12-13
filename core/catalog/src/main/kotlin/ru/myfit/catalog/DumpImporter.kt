package ru.myfit.catalog

import org.json.JSONObject
import ru.myfit.nutrition.SqlGateway
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Импортёр RU-дампа формата tools/make_ru_dump.py (ТЗ §8.1):
 * `myfit-ru-YYYYMM.jsonl.gz` — gzip(JSON Lines), по одному slim-объекту OFF
 * на строку (те же поля, что OffParser: code, product_name, brands,
 * nutriments{...}, nutriscore_grades/nutriscore_grade, image_url,
 * last_modified_t, serving_quantity).
 *
 * Bulk-инспорт в products одним транзакционным прогоном; строки без
 * калорийности/имени/кода отбрасываются тем же порогом, что и live-OFF
 * (OffParser.parseProductObject). Версия среза кладётся в SettingsKv-ключ
 * `dump_version` (значение передаёт вызывающий — core не знает SharedPreferences).
 */
class DumpImporter(private val gateway: SqlGateway) {

    data class Report(val inserted: Int, val skipped: Int)

    /**
     * Импорт gzip-ного JSONL-потока. source='dump', external_id=code.
     * Повтор того же кода — UPDATE (переимпорт более свежего среза).
     * Возвращает число вставленных/обновленных и отброшенных строк.
     */
    fun import(gz: InputStream, nowMs: Long = System.currentTimeMillis()): Report {
        var inserted = 0
        var skipped = 0
        val reader = BufferedReader(InputStreamReader(GZIPInputStream(gz), Charsets.UTF_8))
        gateway.exec("BEGIN IMMEDIATE")
        try {
            var line = reader.readLine()
            while (line != null) {
                val trimmed = line.trim()
                line = reader.readLine()
                if (trimmed.isEmpty()) continue
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                val p = obj?.let { OffParser.parseProductObject(it) }
                if (p == null) { skipped++; continue }
                gateway.exec(
                    """
                    INSERT INTO products(gtin, source, external_id, name, brand, kcal_100g,
                        protein_100g, fat_100g, carb_100g, sugars_100g, sat_fat_100g,
                        nutrition_per, serving_g, nutriscore, image_url, source_updated_t, fetched_at)
                    VALUES (?,'dump',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(gtin) DO UPDATE SET
                        name=excluded.name, brand=excluded.brand, kcal_100g=excluded.kcal_100g,
                        protein_100g=excluded.protein_100g, fat_100g=excluded.fat_100g,
                        carb_100g=excluded.carb_100g, sugars_100g=excluded.sugars_100g,
                        sat_fat_100g=excluded.sat_fat_100g, serving_g=excluded.serving_g,
                        nutriscore=excluded.nutriscore, image_url=excluded.image_url,
                        source_updated_t=excluded.source_updated_t, fetched_at=excluded.fetched_at
                    """.trimIndent(),
                    listOf(
                        p.code, p.code, p.name, p.brand,
                        p.nutriments.kcal100g, p.nutriments.protein100g, p.nutriments.fat100g,
                        p.nutriments.carb100g, p.nutriments.sugars100g, p.nutriments.satFat100g,
                        p.nutriments.nutritionPer, p.nutriments.servingG, p.nutriscore,
                        p.imageUrl, p.lastModifiedT, nowMs,
                    ),
                )
                inserted++
            }
            gateway.exec("COMMIT")
        } catch (e: Exception) {
            runCatching { gateway.exec("ROLLBACK") }
            throw e
        }
        return Report(inserted, skipped)
    }

    companion object {
        /** Ключ версии среза дампа в SettingsKv (значение — 'YYYYMM'). */
        const val KEY_DUMP_VERSION = "dump_version"
    }
}
