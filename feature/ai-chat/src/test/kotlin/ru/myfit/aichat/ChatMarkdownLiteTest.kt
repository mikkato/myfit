package ru.myfit.aichat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Мини-рендер ответа ассистента (аудит 13.12): русские числа/даты в plain-тексте,
 * bold-разметка снимает звёздочки и оборачивается span'ом (проверка flat-текста).
 */
class ChatMarkdownLiteTest {

    private val nbsp = "\u00A0"

    @Test
    fun `decimal — точка становится запятой, целая часть группируется`() {
        assertEquals("2${nbsp}466,8 ккал", ChatMarkdownLite.formatNumbers("2466.8 ккал"))
    }

    @Test
    fun `decimal — версии и даты не трогаем точками`() {
        assertEquals("0.1.0", ChatMarkdownLite.formatNumbers("0.1.0"))
        assertEquals("13:45:30", ChatMarkdownLite.formatNumbers("13:45:30"))
    }

    @Test
    fun `longInt — группы тысяч через nbsp`() {
        assertEquals("150${nbsp}000", ChatMarkdownLite.formatNumbers("150000"))
        assertEquals("1${nbsp}234${nbsp}567", ChatMarkdownLite.formatNumbers("1234567"))
        // одинокий 4-значный год не должен дробиться на группы
        assertEquals("2026 год", ChatMarkdownLite.formatNumbers("2026 год"))
    }

    @Test
    fun `isoDate — ГГГГ-ММ-ДД в русскую дату`() {
        assertEquals(
            "13${nbsp}декабря${nbsp}2026",
            ChatMarkdownLite.formatNumbers("2026-12-13"),
        )
        // мусорная дата остаётся как есть
        assertEquals("2026-13-45", ChatMarkdownLite.formatNumbers("2026-13-45"))
    }

    @Test
    fun `render — markdown-жирный снимает звёздочки, плоский текст без них`() {
        val out = ChatMarkdownLite.render("Остаток: **2466.8 ккал** (норма 2466.8)")
        assertEquals(
            "Остаток: 2${nbsp}466,8 ккал (норма 2${nbsp}466,8)",
            out.text,
        )
        assertEquals(1, out.spanStyles.count { it.item.fontWeight != null })
    }

    @Test
    fun `render — нечётные звёздочки остаются текстом`() {
        val out = ChatMarkdownLite.render("звёздочка * вот")
        assertEquals("звёздочка * вот", out.text)
    }
}
