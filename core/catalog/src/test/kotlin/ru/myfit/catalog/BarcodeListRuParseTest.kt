package ru.myfit.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Парсер barcode-list.ru (ступень name-only, 19.12): первая строка таблицы
 * определений, entities, отсутствие таблицы → null. Фикстура — реальный HTML
 * страницы поиска (срез 19.12, код 4607053473544).
 */
class BarcodeListRuParseTest {

    @Test
    fun `first definition row name wins`() {
        val html = """
            <table class="randomBarcodes">
              <tr><th>№</th><th>Штрих-код</th><th>Наименование</th></tr>
              <tr class="even">
                <td style="text-align: right;">1</td>
                <td style="text-align: left;"> 4607053473544</td>
                <td style="text-align: left;"> МОЛОКО ПРОСТОКВАШИНО 2.5 ПР  0.95</td>
              </tr>
              <tr class=" odd">
                <td style="text-align: right;">2</td>
                <td style="text-align: left;"> 4607053473544</td>
                <td style="text-align: left;"> ДРУГОЕ НАЗВАНИЕ</td>
              </tr>
            </table>
        """.trimIndent()
        assertEquals("МОЛОКО ПРОСТОКВАШИНО 2.5 ПР  0.95", BarcodeListRu.parseName(html))
    }

    @Test
    fun `entities decoded and digits skipped`() {
        val html = """
            randomBarcodes
            <td style="text-align: left;"> 4607053473544</td>
            <td style="text-align: left;"> Сыр &quot;Российский&quot;&#039; 45%</td>
        """.trimIndent()
        assertEquals("Сыр \"Российский\"' 45%", BarcodeListRu.parseName(html))
    }

    @Test
    fun `page without table gives null`() {
        assertNull(BarcodeListRu.parseName("<html><body>Поиск:9999999999999</body></html>"))
        assertNull(BarcodeListRu.parseName("randomBarcodes <p>пусто</p>"))
    }

    @Test
    fun `short code never hits the network path`() {
        // nameByCode(<8 цифр) обязан вернуть null без транспорта-заглушки.
        assertNull(BarcodeListRu.nameByCode("12345"))
    }
}
