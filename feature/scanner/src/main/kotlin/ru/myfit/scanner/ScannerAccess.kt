package ru.myfit.scanner

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import ru.myfit.model.MyFitFlags

/**
 * Чистая функция порога доступа к сканеру (тестируется без Android-контекста).
 * [granted] — итог ContextCompat.checkSelfPermission(CAMERA).
 * Порт ScannerAccess.kt из MyAssist (ТЗ §3.2).
 */
fun scannerAccessGranted(granted: Boolean): Boolean = granted

/** Запрос CAMERA обязателен: CameraX-превью — не TakePicture-intent. */
fun hasCameraPermission(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

/**
 * Гейт фичи «Сканер штрихкодов» — порт донорского SCANNER_ENABLED, но гейт
 * живёт в [MyFitFlags] (:core:model, ТЗ §3.2 «ScannerAccess.kt (SCANNER_ENABLED→MyFitFlags)»):
 * false — вход в сканер из интерфейса скрыт.
 */
val SCANNER_ENABLED: Boolean get() = MyFitFlags.SCANNER_ENABLED
