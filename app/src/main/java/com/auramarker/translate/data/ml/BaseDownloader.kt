package com.auramarker.translate.data.ml

import android.util.Log
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * 模型下载基础工具类
 *
 * 封装通用的 HTTP 下载能力：
 * - 单文件下载（临时文件 + 原子重命名）
 * - 自动重试（指数退避）
 * - 多镜像源回退
 *
 * 子类只需关注模型元数据和后处理逻辑（如解压），无需重复实现下载细节。
 */
abstract class BaseDownloader(
    protected val okHttpClient: OkHttpClient,
) {
    companion object {
        private const val TAG = "BaseDownloader"
        private const val DEFAULT_MAX_RETRIES = 3
        private const val DEFAULT_BUFFER_SIZE = 8192
    }

    protected open val maxRetries: Int = DEFAULT_MAX_RETRIES

    /**
     * 下载单个文件到指定路径（临时文件 + 原子重命名）
     *
     * @param url 完整下载 URL
     * @param targetFile 目标文件
     * @param onProgress 可选的进度回调（0.0 ~ 1.0）
     */
    protected fun doDownload(
        url: String,
        targetFile: File,
        onProgress: ((Float) -> Unit)? = null,
    ) {
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download failed: HTTP ${response.code}")
            }

            val body = response.body ?: throw IOException("Empty response body")
            val totalBytes = body.contentLength()
            val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")

            try {
                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var downloadedBytes = 0L
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            if (totalBytes > 0 && onProgress != null) {
                                onProgress(downloadedBytes.toFloat() / totalBytes)
                            }
                        }
                    }
                }

                if (!tempFile.renameTo(targetFile)) {
                    throw IOException("Failed to rename temp file to ${targetFile.name}")
                }

                Log.d(TAG, "Download complete: ${targetFile.name} (${targetFile.length()} bytes)")
            } finally {
                if (tempFile.exists()) tempFile.delete()
            }
        }
    }

    /**
     * 带自动重试的下载（指数退避）
     */
    protected suspend fun downloadWithRetry(
        url: String,
        targetFile: File,
        onProgress: ((Float) -> Unit)? = null,
    ) {
        var lastError: Exception? = null
        for (attempt in 1..maxRetries) {
            try {
                doDownload(url, targetFile, onProgress)
                return
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Download attempt $attempt/$maxRetries failed: ${e.message}")
                if (attempt < maxRetries) {
                    delay(1000L * attempt)
                }
            }
        }
        throw lastError ?: IOException("Download failed after $maxRetries attempts")
    }

    /**
     * 多镜像源下载（逐个尝试，首个成功即返回）
     *
     * @param mirrors 镜像源基础 URL 列表
     * @param buildUrl 根据 mirror 基础 URL 生成完整下载 URL 的 lambda
     * @param targetFile 目标文件
     * @param onProgress 可选的进度回调
     */
    protected suspend fun downloadWithMirrors(
        mirrors: List<String>,
        buildUrl: (mirror: String) -> String,
        targetFile: File,
        onProgress: ((Float) -> Unit)? = null,
    ) {
        var lastError: Exception? = null
        for (mirror in mirrors) {
            val fullUrl = buildUrl(mirror)
            try {
                Log.d(TAG, "Trying mirror: $fullUrl")
                downloadWithRetry(fullUrl, targetFile, onProgress)
                return
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Mirror failed: $mirror — ${e.message}")
            }
        }
        throw lastError ?: IOException("All mirrors failed for ${targetFile.name}")
    }

    /**
     * 批量下载文件（带镜像回退），跳过已存在的文件
     *
     * @param targetDir 目标目录
     * @param mirrors 镜像源列表
     * @param files 待下载文件列表（远程文件名 → 本地文件名）
     * @param buildUrl 根据 mirror 和远程文件名生成完整下载 URL
     * @param onFileProgress 每个文件完成后的总体进度回调（0.0 ~ 1.0）
     */
    protected suspend fun downloadBatch(
        targetDir: File,
        mirrors: List<String>,
        files: List<Pair<String, String>>,
        buildUrl: (mirror: String, remoteFile: String) -> String,
        onFileProgress: ((Float) -> Unit)? = null,
    ) {
        if (!targetDir.exists()) targetDir.mkdirs()
        val totalFiles = files.size

        for ((index, filePair) in files.withIndex()) {
            val (remoteFile, localName) = filePair
            val targetFile = File(targetDir, localName)

            if (targetFile.exists() && targetFile.length() > 0) {
                Log.d(TAG, "File already exists, skipping: $localName")
                onFileProgress?.invoke((index + 1).toFloat() / totalFiles)
                continue
            }

            downloadWithMirrors(
                mirrors = mirrors,
                buildUrl = { mirror -> buildUrl(mirror, remoteFile) },
                targetFile = targetFile,
            )
            onFileProgress?.invoke((index + 1).toFloat() / totalFiles)
        }
    }
}
