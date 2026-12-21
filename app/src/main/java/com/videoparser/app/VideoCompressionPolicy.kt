package com.videoparser.app

/** 体积优先模式的目标：720P 级别的 H.264，视频约 1.5 Mbps，音频按约 128 kbps 估算。 */
const val SIZE_FIRST_VIDEO_BITRATE = 1_500_000
const val SIZE_FIRST_AUDIO_BITRATE_ESTIMATE = 128_000
const val SIZE_FIRST_LANDSCAPE_HEIGHT = 720
const val SIZE_FIRST_PORTRAIT_HEIGHT = 1280

/** 本地视频元数据，用于判断是否需要压缩以及确定缩放目标。 */
data class VideoSourceInfo(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int = 0,
    val durationMs: Long,
    val bitrate: Long = 0L,
    val isHdr: Boolean = false
)

/**
 * 返回缩放后的目标高度；源视频已经不超过目标清晰度时返回 null（不做放大）。
 * 横屏按高度 720，竖屏按高度 1280（即短边 720）。
 */
fun targetCompressionHeight(info: VideoSourceInfo): Int? {
    if (info.width <= 0 || info.height <= 0) return null
    val rotation = ((info.rotationDegrees % 360) + 360) % 360
    val rotated = rotation == 90 || rotation == 270
    val displayWidth = if (rotated) info.height else info.width
    val displayHeight = if (rotated) info.width else info.height
    val targetHeight = if (displayWidth >= displayHeight) {
        SIZE_FIRST_LANDSCAPE_HEIGHT
    } else {
        SIZE_FIRST_PORTRAIT_HEIGHT
    }
    return if (displayHeight > targetHeight) targetHeight else null
}

/** 按目标码率与时长估算压缩后字节数。 */
fun estimateCompressedSizeBytes(
    durationMs: Long,
    videoBitrate: Int = SIZE_FIRST_VIDEO_BITRATE,
    audioBitrate: Int = SIZE_FIRST_AUDIO_BITRATE_ESTIMATE
): Long {
    val safeDuration = durationMs.coerceAtLeast(0L)
    val totalBitrate = videoBitrate.coerceAtLeast(0).toLong() +
        audioBitrate.coerceAtLeast(0).toLong()
    return safeDuration * totalBitrate / 8000L
}

/**
 * 源文件已经很小、元数据不完整或 HDR 视频时保持原文件；
 * 只有预计压缩后确实更小时才执行转码。
 */
fun shouldCompressVideo(sourceBytes: Long, info: VideoSourceInfo?): Boolean {
    if (info == null || sourceBytes <= 0L) return false
    if (info.width <= 0 || info.height <= 0 || info.durationMs <= 0L) return false
    if (info.isHdr) return false
    return sourceBytes > estimateCompressedSizeBytes(info.durationMs)
}
