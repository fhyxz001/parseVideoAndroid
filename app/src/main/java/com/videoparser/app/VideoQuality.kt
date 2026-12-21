package com.videoparser.app

/** 首页下载偏好：默认画质优先，也可切换为体积优先。 */
enum class DownloadQualityPreference {
    QUALITY_FIRST,
    SIZE_FIRST
}

/** 解析服务返回的一个清晰度候选；缺少的元数据保持为 0 / 空字符串。 */
data class VideoVariant(
    val url: String,
    val label: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Long = 0L,
    val sizeBytes: Long = 0L
)

/**
 * 按用户偏好从多个清晰度候选中选出下载地址。
 * 缺少足够元数据时逐级降级比较，最终保持候选原有顺序。
 */
fun selectVideoVariantUrl(
    variants: List<VideoVariant>,
    preference: DownloadQualityPreference,
    fallbackUrl: String = ""
): String {
    val candidates = variants
        .filter { it.url.isNotBlank() }
        .distinctBy { it.url.trim() }
    if (candidates.isEmpty()) return fallbackUrl.trim()

    val selected = when (preference) {
        DownloadQualityPreference.QUALITY_FIRST -> candidates.sortedWith(
            compareByDescending<VideoVariant> { resolutionScore(it) }
                .thenByDescending { labelRank(it.label) }
                .thenByDescending { it.bitrate }
                .thenByDescending { it.sizeBytes }
        )

        DownloadQualityPreference.SIZE_FIRST -> selectSmallest(candidates)
    }
    return selected.first().url.trim()
}

/**
 * 体积优先时是否还需要本地转码：
 * 若解析服务已经提供了比画质优先更小的直链，则直接下载该直链，不再转码。
 */
fun shouldTranscodeForSizePriority(
    variants: List<VideoVariant>,
    selectedUrl: String
): Boolean {
    val bestQualityUrl = selectVideoVariantUrl(
        variants = variants,
        preference = DownloadQualityPreference.QUALITY_FIRST,
        fallbackUrl = selectedUrl
    )
    return bestQualityUrl.isBlank() || bestQualityUrl.trim() == selectedUrl.trim()
}

private fun selectSmallest(candidates: List<VideoVariant>): List<VideoVariant> {
    if (candidates.all { it.sizeBytes > 0L }) return candidates.sortedBy { it.sizeBytes }
    if (candidates.all { it.bitrate > 0L }) return candidates.sortedBy { it.bitrate }
    if (candidates.all { resolutionScore(it) > 0L }) return candidates.sortedBy { resolutionScore(it) }
    return candidates.sortedWith(
        compareBy<VideoVariant> { it.sizeBytes.takeIf { size -> size > 0L } ?: Long.MAX_VALUE }
            .thenBy { it.bitrate.takeIf { bitrate -> bitrate > 0L } ?: Long.MAX_VALUE }
            .thenBy { resolutionScore(it).takeIf { score -> score > 0L } ?: Long.MAX_VALUE }
            .thenBy { labelRank(it.label).takeIf { rank -> rank > 0 } ?: Int.MAX_VALUE }
    )
}

/** 用像素数量衡量分辨率；没有宽高时尝试从“1080P / 720P / 4K”等标签推断。 */
private fun resolutionScore(variant: VideoVariant): Long {
    val width = variant.width.coerceAtLeast(0)
    val height = variant.height.coerceAtLeast(0)
    if (width > 0 && height > 0) return width.toLong() * height

    val labelScore = labelResolutionScore(variant.label)
    if (labelScore > 0L) return labelScore

    val longEdge = maxOf(width, height).toLong()
    return if (longEdge > 0L) longEdge * longEdge * 9 / 16 else 0L
}

private val resolutionPattern = Regex("""(?i)(\d{3,4})\s*p""")

private fun labelResolutionScore(label: String): Long {
    val normalized = label.lowercase()
    val height = resolutionPattern.find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        ?: when {
            normalized.contains("8k") -> 4320
            normalized.contains("4k") || normalized.contains("uhd") -> 2160
            normalized.contains("2k") -> 1440
            else -> 0
        }
    return if (height > 0) height.toLong() * height * 16 / 9 else 0L
}

private fun labelRank(label: String): Int {
    val normalized = label.lowercase()
    return when {
        normalized.contains("8k") -> 100
        normalized.contains("4k") || normalized.contains("2160") || normalized.contains("uhd") -> 95
        normalized.contains("原画") -> 93
        normalized.contains("蓝光") || normalized.contains("2k") || normalized.contains("1440") -> 90
        normalized.contains("超清") || normalized.contains("1080") || normalized.contains("full") -> 80
        normalized.contains("高清") || normalized.contains("720") || normalized.contains("hd") -> 70
        normalized.contains("标清") || normalized.contains("480") -> 50
        normalized.contains("流畅") || normalized.contains("360") ||
            normalized.contains("省流") || normalized.contains("低清") -> 30
        else -> 0
    }
}
