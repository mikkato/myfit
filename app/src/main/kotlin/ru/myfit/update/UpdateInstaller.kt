package ru.myfit.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Запуск установки APK: FileProvider (`ru.myfit.fileprovider`, xml/file_paths —
 * cache-path `update/`) + FLAG_GRANT_READ_URI_PERMISSION. Если разрешение на
 * установку из неизвестных источников не выдано — [requestUnknownSources]
 * (экран системных настроек), а не мёртвый интент.
 */
object UpdateInstaller {

    /** Можно ли просить установку APK (Settings.canRequestPackageInstalls). */
    fun canInstall(context: Context): Boolean {
        val pm = context.packageManager
        return pm.canRequestPackageInstalls()
    }

    /** Интент «установить пакет» на скачанный APK через FileProvider. */
    fun installIntent(context: Context, apkFile: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(context, FILEPROVIDER_AUTHORITY, apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    /**
     * Попытка установить: true — диалог установки открыт; false — нет
     * разрешения на неизвестные источники (зови [openUnknownSourcesSettings]).
     */
    fun install(context: Context, apkFile: File): Boolean {
        if (!canInstall(context)) return false
        return runCatching { context.startActivity(installIntent(context, apkFile)) }.isSuccess
    }

    /** Экран системных настроек «установка неизвестных приложений» для myfit. */
    fun openUnknownSourcesSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    const val FILEPROVIDER_AUTHORITY = "ru.myfit.fileprovider"
}
