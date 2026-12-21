package com.videoparser.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class Author(val name: String)

data class VideoData(
    val videoUrl: String,
    val coverUrl: String,
    val title: String,
    val author: Author?,
    /** 解析服务返回的清晰度候选；仅返回单一地址时也包含该地址。 */
    val variants: List<VideoVariant> = emptyList()
)

sealed class ParseResult {
    data class Success(val data: VideoData) : ParseResult()
    data class Error(val message: String) : ParseResult()
}

object VideoApi {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun parse(url: String, baseUrl: String): ParseResult = withContext(Dispatchers.IO) {
        try {
            val base = baseUrl.trim().trimEnd('/')
            if (base.isEmpty()) {
                return@withContext ParseResult.Error("请先在设置中填写解析服务器地址")
            }
            val encoded = URLEncoder.encode(url.trim(), "UTF-8")
            val request = Request.Builder()
                .url("$base/video/share/url/parse?url=$encoded")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful || body.isNullOrBlank()) {
                    return@withContext ParseResult.Error("请求失败，请重试")
                }
                val json = JSONObject(body)
                if (json.optInt("code") != 200) {
                    return@withContext ParseResult.Error(json.optString("msg", "解析失败"))
                }
                val data = json.optJSONObject("data")
                    ?: return@withContext ParseResult.Error("解析失败")
                val authorObj = data.optJSONObject("author")
                val authorName = authorObj?.optString("name").orEmpty()
                val variants = extractVariants(data)
                val legacyUrl = data.optString("video_url").trim()
                val primaryUrl = selectVideoVariantUrl(
                    variants = variants,
                    preference = DownloadQualityPreference.QUALITY_FIRST,
                    fallbackUrl = legacyUrl
                )
                ParseResult.Success(
                    VideoData(
                        videoUrl = primaryUrl,
                        coverUrl = data.optString("cover_url"),
                        title = data.optString("title"),
                        author = if (authorName.isNotBlank()) Author(authorName) else null,
                        variants = variants
                    )
                )
            }
        } catch (e: Exception) {
            ParseResult.Error("网络错误，请检查网络")
        }
    }

    private val variantContainerKeys = listOf(
        "video_variants", "videoVariants",
        "video_data", "videoData",
        "videos", "video_list", "videoList",
        "video_urls", "videoUrls",
        "qualities", "quality_list", "qualityList",
        "variants"
    )

    /**
     * 兼容 parse-video-py 的单一 video_url，也接受扩展解析服务返回的多清晰度列表，
     * 例如 data.video_data / data.videos / data.qualities 中的 {url, quality, width, height, bit_rate, size}。
     */
    internal fun extractVariants(data: JSONObject): List<VideoVariant> {
        val byUrl = LinkedHashMap<String, VideoVariant>()

        fun add(variant: VideoVariant?) {
            if (variant == null) return
            val url = variant.url.trim()
            if (url.isEmpty()) return
            val clean = variant.copy(url = url)
            byUrl[url] = mergeVariant(byUrl[url], clean)
        }

        val legacyUrl = data.optString("video_url").trim()
        if (legacyUrl.isNotEmpty()) {
            add(
                VideoVariant(
                    url = legacyUrl,
                    label = firstString(
                        data, "video_quality", "quality", "definition", "resolution", "video_definition"
                    ),
                    width = firstPositiveInt(data, "video_width", "width"),
                    height = firstPositiveInt(data, "video_height", "height"),
                    bitrate = firstPositiveLong(
                        data, "video_bit_rate", "bit_rate", "bitrate", "bitRate"
                    ),
                    sizeBytes = firstPositiveLong(
                        data, "video_size", "file_size", "fileSize", "size"
                    )
                )
            )
        }

        data.optJSONObject("video")?.let { video ->
            add(parseVariantObject(video))
            collectNestedVariantNodes(video, ::add)
        }

        for (key in variantContainerKeys) {
            collectVariants(data.opt(key), ::add)
        }
        return byUrl.values.toList()
    }

    private fun collectNestedVariantNodes(node: JSONObject, add: (VideoVariant?) -> Unit) {
        for (key in listOf("url_list", "list", "items", "data", "variants", "qualities")) {
            val child = node.opt(key) ?: continue
            if (child is JSONArray || child is JSONObject) {
                collectVariants(child, add)
            }
        }
    }

    private fun collectVariants(
        node: Any?,
        add: (VideoVariant?) -> Unit,
        fallbackLabel: String = ""
    ) {
        when (node) {
            is JSONArray -> {
                for (index in 0 until node.length()) {
                    val item = node.opt(index)
                    when (item) {
                        is JSONObject -> {
                            add(parseVariantObject(item, fallbackLabel))
                            collectNestedVariantNodes(item, add)
                        }
                        is String -> if (looksLikeUrl(item)) {
                            add(VideoVariant(url = item.trim(), label = fallbackLabel))
                        }
                        is JSONArray, is JSONObject -> collectVariants(item, add, fallbackLabel)
                    }
                }
            }

            is JSONObject -> {
                val direct = parseVariantObject(node, fallbackLabel)
                if (direct != null) {
                    add(direct)
                    collectNestedVariantNodes(node, add)
                } else {
                    // 兼容 {"1080P": "https://...", "720P": "https://..."} 这类按清晰度分组的映射。
                    for (key in node.keys()) {
                        when (val child = node.opt(key)) {
                            is String -> if (looksLikeUrl(child)) {
                                add(VideoVariant(url = child.trim(), label = key))
                            }
                            is JSONObject, is JSONArray -> collectVariants(child, add, key)
                        }
                    }
                }
            }

            is String -> if (looksLikeUrl(node)) {
                add(VideoVariant(url = node.trim(), label = fallbackLabel))
            }
        }
    }

    private fun parseVariantObject(obj: JSONObject, fallbackLabel: String = ""): VideoVariant? {
        val directUrl = firstString(
            obj, "url", "video_url", "play_url", "download_url", "src", "baseUrl", "base_url"
        ).takeIf { looksLikeUrl(it) }.orEmpty()
        val url = directUrl.ifEmpty {
            val list = obj.optJSONArray("url_list")
            var nestedUrl = ""
            if (list != null) {
                for (index in 0 until list.length()) {
                    val candidate = list.optString(index).trim()
                    if (looksLikeUrl(candidate)) {
                        nestedUrl = candidate
                        break
                    }
                }
            }
            nestedUrl
        }.trim()
        if (url.isEmpty()) return null

        val label = firstString(
            obj, "quality", "definition", "label", "resolution", "format", "name", "desc",
            "quality_name", "quality_desc"
        ).ifEmpty { fallbackLabel }

        return VideoVariant(
            url = url,
            label = label,
            width = firstPositiveInt(obj, "width", "video_width", "w"),
            height = firstPositiveInt(obj, "height", "video_height", "h"),
            bitrate = firstPositiveLong(
                obj, "bit_rate", "bitrate", "bitRate", "br", "avg_bitrate", "avgBitrate"
            ),
            sizeBytes = firstPositiveLong(
                obj, "size", "file_size", "fileSize", "data_size", "dataSize",
                "content_length", "contentLength", "bytes"
            )
        )
    }

    private fun mergeVariant(existing: VideoVariant?, incoming: VideoVariant): VideoVariant {
        if (existing == null) return incoming
        return existing.copy(
            label = existing.label.ifBlank { incoming.label },
            width = existing.width.takeIf { it > 0 } ?: incoming.width,
            height = existing.height.takeIf { it > 0 } ?: incoming.height,
            bitrate = existing.bitrate.takeIf { it > 0L } ?: incoming.bitrate,
            sizeBytes = existing.sizeBytes.takeIf { it > 0L } ?: incoming.sizeBytes
        )
    }

    private fun looksLikeUrl(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("//")
    }

    private fun firstString(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            when (val raw = obj.opt(key)) {
                is String -> if (raw.isNotBlank()) return raw.trim()
                is Number -> return raw.toString()
            }
        }
        return ""
    }

    private fun firstPositiveInt(obj: JSONObject, vararg keys: String): Int {
        for (key in keys) {
            val value = when (val raw = obj.opt(key)) {
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                else -> null
            }
            if (value != null && value > 0) return value
        }
        return 0
    }

    private fun firstPositiveLong(obj: JSONObject, vararg keys: String): Long {
        for (key in keys) {
            val value = when (val raw = obj.opt(key)) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull()
                else -> null
            }
            if (value != null && value > 0L) return value
        }
        return 0L
    }
}
