package com.auramarker.translate.domain.model

/**
 * 模型下载信息
 */
data class ModelInfo(
    val id: String,
    val displayName: String,
    val description: String,
    val type: ModelType,
    val sizeBytes: Long,
    val downloadedBytes: Long = 0,
    val status: DownloadStatus = DownloadStatus.NOT_DOWNLOADED,
) {
    val progressPercent: Float
        get() = if (sizeBytes > 0) (downloadedBytes.toFloat() / sizeBytes).coerceIn(0f, 1f) else 0f
}

enum class ModelType {
    SPEECH_RECOGNITION,
    TRANSLATION,
}

enum class DownloadStatus {
    NOT_DOWNLOADED,
    DOWNLOADING,
    DOWNLOADED,
    ERROR,
}
