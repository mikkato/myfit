package ru.myfit.reports

import java.time.ZoneId

/**
 * Сборка Markdown-отчёта (§2, §9): шапка (тип/период/дата сборки/источники),
 * секции (dataLines + опциональная проза под заголовком), dry-сборка без прозы
 * (§7.1). Канон — Markdown (R-7); рендереры PDF/DOCX читают этот же текст.
 */
object ReportComposer {

    /** Плашка секции, где ИИ-анализ не состоялся/недоступен (§2, §7.1). */
    const val NO_AI_MARK = "_Раздел без ИИ-анализа_"

    /** Строка dry-отчёта в шапке (§7.1). */
    const val DRY_HEADER_LINE = "Сводка без ИИ-анализа"

    /** Заголовок отчёта: «<тип за периода>». */
    fun title(brief: DataBrief): String =
        "${brief.meta.type.title}: ${brief.meta.fromDay} — ${brief.meta.toDay}"

    /**
     * Полный md. [proseById] — прозаический текст секций (id → текст); секции
     * без записи остаются dry. [dry] — флаг «без ИИ» (строка в шапке, §7.1).
     */
    fun compose(
        brief: DataBrief,
        proseById: Map<String, String>,
        dry: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        appendLine("# ${title(brief)}")
        appendLine()
        appendLine("- Период: ${brief.meta.fromDay} — ${brief.meta.toDay}")
        brief.meta.ownerName?.let { appendLine("- Владелец: $it") }
        appendLine("- Дата сборки: ${formatStamp(brief.meta.createdAtMs, zone)}")
        appendLine("- Источники данных: ${brief.meta.sources.joinToString(", ")}")
        if (dry) {
            appendLine("- $DRY_HEADER_LINE")
        }
        appendLine()
        brief.sections.forEach { section ->
            append(sectionBlock(section, proseById[section.id], withProse = section.prose))
            appendLine()
            appendLine()
        }
    }.trimEnd() + "\n"

    /** Dry-сборка: meta + dataLines без прозы (§7.1 — цифры сами по себе ценность). */
    fun composeDry(brief: DataBrief, zone: ZoneId = ZoneId.systemDefault()): String =
        compose(brief, proseById = emptyMap(), dry = true, zone = zone)

    /**
     * Блок одной секции: `## заголовок`, dataLines, проза (или плашка, если
     * проза запрошена, но пуста). noData-секции печатаются как есть (§1.4).
     */
    fun sectionBlock(section: BriefSection, prose: String?, withProse: Boolean = section.prose): String =
        buildString {
            appendLine("## ${section.title}")
            appendLine()
            append(section.dataLines.trimEnd())
            if (withProse) {
                appendLine()
                appendLine()
                val trimmed = prose?.trim().orEmpty()
                if (trimmed.isEmpty()) append(NO_AI_MARK) else append(trimmed)
            }
        }

    /**
     * Замена прозаического блока одной секции (rewriteSection, §2): находит
     * заголовок `## <title>` по id-маркеру секции в исходном md и под заголовком
     * заменяет текст до следующего `## ` (или конца). Без переписывания всего md.
     */
    fun replaceSectionProse(md: String, sectionTitle: String, newProse: String): String {
        val header = "## $sectionTitle\n"
        val start = md.indexOf(header)
        if (start < 0) return md
        val bodyStart = start + header.length
        val nextSection = md.indexOf("\n## ", bodyStart).let { if (it < 0) md.length else it + 1 }
        // Тело = dataLines + пустая строка + проза; проза — после последней
        // двойной пустой строки перед следующим заголовком. Надёжнее: пересобираем
        // тело из dataLines (они до первого пустого блока) + новая проза.
        val body = md.substring(bodyStart, nextSection).trim('\n')
        val dataEnd = body.indexOf("\n\n")
        val dataLines = if (dataEnd < 0) body else body.substring(0, dataEnd)
        val rebuilt = "\n\n$dataLines\n\n${newProse.trim()}\n\n"
        return md.substring(0, start) + header + rebuilt + md.substring(nextSection)
    }
}
