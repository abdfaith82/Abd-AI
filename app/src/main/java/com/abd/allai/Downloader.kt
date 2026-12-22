package com.abd.allai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSec: Double
) {
    val fraction: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    val percent: Int get() = (fraction * 100).toInt()
}

/**
 * Resumable HTTP download with Range requests.
 * Writes to "<name>.part"; only renames to the final file after the size
 * matches the expected size exactly, so a partial file is never trusted.
 * Redirects are followed manually so the Range header survives them
 * (Hugging Face redirects to a CDN).
 */
object Downloader {

    suspend fun download(
        url: String,
        partFile: File,
        finalFile: File,
        expectedBytes: Long,
        onProgress: (DownloadProgress) -> Unit
    ) {
        withContext(Dispatchers.IO) {
            partFile.parentFile?.mkdirs()
            if (partFile.exists() && partFile.length() > expectedBytes) partFile.delete()
            if (partFile.exists() && partFile.length() == expectedBytes) {
                finish(partFile, finalFile, expectedBytes)
                onProgress(DownloadProgress(expectedBytes, expectedBytes, 0.0))
                return@withContext
            }

            var currentUrl = url
            var redirects = 0
            while (true) {
                val existing = if (partFile.exists()) partFile.length() else 0L
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "AbdAI/1.0 Android")
                    if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
                }
                try {
                    val code = conn.responseCode
                    when {
                        code in 301..308 -> {
                            val location = conn.getHeaderField("Location")
                                ?: throw IOException("إعادة توجيه بلا عنوان")
                            if (++redirects > 10) throw IOException("إعادة توجيه كثيرة جدًا")
                            currentUrl = URL(URL(currentUrl), location).toString()
                            continue
                        }
                        code == 416 && existing == expectedBytes -> {
                            finish(partFile, finalFile, expectedBytes)
                            onProgress(DownloadProgress(expectedBytes, expectedBytes, 0.0))
                            return@withContext
                        }
                        code == 200 || code == 206 -> {
                            val append = code == 206 && existing > 0
                            var downloaded = if (append) existing else 0L
                            var lastReportTime = System.currentTimeMillis()
                            var lastReportBytes = downloaded
                            var speed = 0.0
                            onProgress(DownloadProgress(downloaded, expectedBytes, 0.0))
                            conn.inputStream.use { input ->
                                FileOutputStream(partFile, append).use { output ->
                                    val buffer = ByteArray(256 * 1024)
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        output.write(buffer, 0, read)
                                        downloaded += read
                                        val now = System.currentTimeMillis()
                                        if (now - lastReportTime >= 300) {
                                            val instant =
                                                (downloaded - lastReportBytes) * 1000.0 /
                                                    (now - lastReportTime)
                                            speed = if (speed == 0.0) instant
                                            else speed * 0.6 + instant * 0.4
                                            lastReportTime = now
                                            lastReportBytes = downloaded
                                            onProgress(
                                                DownloadProgress(downloaded, expectedBytes, speed)
                                            )
                                        }
                                    }
                                    output.flush()
                                }
                            }
                            val actual = partFile.length()
                            if (actual != expectedBytes) {
                                throw IOException(
                                    "حجم غير مكتمل: ${formatBytes(actual)} من " +
                                        "${formatBytes(expectedBytes)} — اضغط استئناف لإكماله"
                                )
                            }
                            finish(partFile, finalFile, expectedBytes)
                            onProgress(DownloadProgress(expectedBytes, expectedBytes, speed))
                            return@withContext
                        }
                        else -> throw IOException("فشل التنزيل (HTTP $code)")
                    }
                } catch (e: CancellationException) {
                    conn.disconnect()
                    throw e
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    private fun finish(partFile: File, finalFile: File, expectedBytes: Long) {
        check(partFile.length() == expectedBytes) { "حجم الملف لا يطابق الحجم المتوقع" }
        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        check(finalFile.length() == expectedBytes) { "تعذر اعتماد الملف المنزّل" }
    }
}
