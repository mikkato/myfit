package ru.myfit.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.myfit.update.DownloadProgress.Downloading
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Скачивание APK по HTTPS (HttpURLConnection + coroutine — DownloadManager на
 * HarmonyOS капризен и не даёт прогресс): поток в `cacheDir/update/myfit-latest.apk`
 * атомарно (`.part` → rename), сверка Content-Length до и фактического размера после.
 *
 * Все состояния — [DownloadProgress] с русскими причинами; resume не поддержан
 * (повторная скачка начинает заново и затирает `.part`).
 */
class ApkDownloader(
    private val context: Context,
    /** Задержка между тиками прогресса, мс (не флудим recomposition). */
    private val progressEveryMs: Long = 200L,
) {

    /** Целевой файл скачки (кэш: система вычистит сама, чистить нечем). */
    fun targetFile(): File = File(updateDir(), APK_FILE_NAME)

    suspend fun download(
        url: String,
        expectedSizeBytes: Long,
        onProgress: (DownloadProgress) -> Unit,
    ): DownloadProgress = withContext<DownloadProgress>(Dispatchers.IO) {
        onProgress(DownloadProgress.Queued)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "myfit-update")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext DownloadProgress.Failed(
                    "Сервер вернул код $code — скачивание не удалось",
                )
            }
            val declared = conn.contentLengthLong
            val total = if (declared > 0L) declared else expectedSizeBytes
            val part = File(updateDir(), APK_FILE_NAME + ".part")
            updateDir().mkdirs()
            var done = 0L
            var lastTick = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastTick >= progressEveryMs) {
                            lastTick = now
                            onProgress(Downloading(done, total))
                        }
                    }
                }
            }
            conn.disconnect()
            conn = null
            // Ожидаем Content-Length или размер из релиза; тишина = честный отказ.
            if (total > 0L && done != total) {
                part.delete()
                return@withContext DownloadProgress.Failed(
                    "Файл докачался неполным — попробуйте ещё раз",
                )
            }
            val target = targetFile()
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.delete()
                return@withContext DownloadProgress.Failed("Не удалось сохранить файл обновления")
            }
            val verified = DownloadProgress.Verified(DownloadedFile(target.absolutePath, target.length()))
            onProgress(verified)
            return@withContext verified
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: IOException) {
            runCatching { conn?.disconnect() }
            return@withContext DownloadProgress.Failed("Скачивание прервано — проверьте интернет и попробуйте ещё раз")
        } catch (t: Throwable) {
            runCatching { conn?.disconnect() }
            return@withContext DownloadProgress.Failed("Не удалось скачать обновление")
        }
    }

    private fun updateDir(): File = File(context.cacheDir, "update").apply { mkdirs() }

    companion object {
        const val APK_FILE_NAME = "myfit-latest.apk"
    }
}
