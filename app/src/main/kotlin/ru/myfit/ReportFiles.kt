package ru.myfit

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import ru.myfit.reports.StoredReport
import ru.myfit.reports.render.DocxWriter
import ru.myfit.reports.render.MarkdownDoc
import ru.myfit.reports.render.PdfAndroidRenderer
import ru.myfit.reports.ui.ReportExportFormat
import ru.myfit.reports.ui.ReportsFormLogic
import java.io.File

/**
 * Файловые операции отчётов (:app, REPORTS-DESIGN §3/§5.3): md — байты канона,
 * pdf — PdfAndroidRenderer (PdfDocument), docx — DocxWriter (чистый OOXML).
 * «Сохранить» — MediaStore Downloads (разрешений не требует, Android 10+ при
 * minSdk 31); «Поделиться» — cache/reports + FileProvider (authority :app,
 * cache-path reports в file_paths.xml). Ошибки — русские строки (доктрина).
 */
object ReportFiles {

    /** Рендер отчёта в байты формата [format]. Бросает Exception — ловит вызывающий. */
    fun render(report: StoredReport, format: ReportExportFormat): ByteArray = when (format) {
        ReportExportFormat.MD -> report.md.toByteArray(Charsets.UTF_8)
        ReportExportFormat.DOCX -> DocxWriter.write(MarkdownDoc.parse(report.md))
        ReportExportFormat.PDF -> {
            val out = java.io.ByteArrayOutputStream()
            check(PdfAndroidRenderer.render(MarkdownDoc.parse(report.md), out)) {
                "Не удалось создать PDF."
            }
            out.toByteArray()
        }
    }

    /** Сохранение в «Загрузки» через MediaStore; @return русская строка-ошибка или null. */
    fun saveToDownloads(
        context: Context,
        report: StoredReport,
        format: ReportExportFormat,
    ): String? = runCatching {
        val name = ReportsFormLogic.fileName(
            typeId = report.type, fromDay = report.periodStart, toDay = report.periodEnd,
            createdAtMs = report.createdAt, format = format,
        )
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, format.mime)
        }
        val uri = context.contentResolver.insert(
            android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
        ) ?: error("Не удалось создать файл в «Загрузках».")
        context.contentResolver.openOutputStream(uri)?.use { it.write(render(report, format)) }
            ?: error("Не удалось открыть файл для записи.")
        null
    }.fold(
        onSuccess = { null },
        onFailure = { "Не удалось сохранить файл. Проверьте разрешения хранилища." },
    )

    /** «Поделиться»: временный файл в cache/reports + ACTION_SEND; null — успех. */
    fun share(
        context: Context,
        report: StoredReport,
        format: ReportExportFormat,
    ): String? = runCatching {
        val name = ReportsFormLogic.fileName(
            typeId = report.type, fromDay = report.periodStart, toDay = report.periodEnd,
            createdAtMs = report.createdAt, format = format,
        )
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, name)
        file.writeBytes(render(report, format))
        val uri: Uri = FileProvider.getUriForFile(context, "ru.myfit.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Поделиться отчётом"))
        null
    }.fold(
        onSuccess = { null },
        onFailure = { "Не удалось подготовить отчёт для отправки." },
    )
}
