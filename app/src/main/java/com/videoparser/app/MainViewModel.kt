package com.videoparser.app

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    var videoUrl by mutableStateOf("")
    var downloadQuality by mutableStateOf(DownloadQualityPreference.QUALITY_FIRST)
    var isParsing by mutableStateOf(false)
    var parseData by mutableStateOf<VideoData?>(null)
    var isDownloading by mutableStateOf(false)
    var downloadPhase by mutableStateOf(DownloadPhase.DOWNLOADING)
    var downloadPercent by mutableIntStateOf(0)
    var downloadedBytes by mutableLongStateOf(0L)
    var downloadTotalBytes by mutableLongStateOf(0L)
    var videoFileSize by mutableLongStateOf(0L)
    var isSavingCover by mutableStateOf(false)
    var showCoverSaveDialog by mutableStateOf(false)

    // 服务器设置
    var serverUrl by mutableStateOf("")
    var serverDraft by mutableStateOf("")
    var showServerSettings by mutableStateOf(false)

    // 剪辑
    var showClipPage by mutableStateOf(false)
    var clipRangeMode by mutableStateOf(ClipRangeMode.DURATION)
    var clipProbing by mutableStateOf(false)
    var clipDurationMs by mutableLongStateOf(0L)
    var clipStartMs by mutableLongStateOf(0L)
    var clipEndMs by mutableLongStateOf(0L)
    var isClipping by mutableStateOf(false)
    var clipPhaseText by mutableStateOf("")
    var clipPercent by mutableIntStateOf(0)

    /** 剪辑成功后的结果文件名；非空表示剪辑页展示完成状态 */
    var clipResultFileName by mutableStateOf<String?>(null)

    private var clipProbe: ClipProbe? = null
    private var clipProbeKey: String? = null
    private var clipJob: Job? = null

    val toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val copyEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)

    private fun toast(message: String) {
        toastEvents.tryEmit(message)
    }

    fun onUrlChanged(value: String) {
        videoUrl = value
    }

    fun onPasted(text: String?) {
        if (!text.isNullOrBlank()) {
            videoUrl = text
            parseData = null
            videoFileSize = 0L
        } else {
            toast("剪贴板为空")
        }
    }

    init {
        serverUrl = SettingsStore.getServer(getApplication())
        downloadQuality = SettingsStore.getDownloadQuality(getApplication())
    }

    fun openServerSettings() {
        serverDraft = serverUrl
        showServerSettings = true
    }

    fun dismissServerSettings() {
        showServerSettings = false
    }

    fun onServerDraftChanged(value: String) {
        serverDraft = value
    }

    fun saveServerSettings() {
        val value = serverDraft.trim().trimEnd('/')
        when {
            value.isNotEmpty() &&
                !value.startsWith("http://") && !value.startsWith("https://") ->
                toast("地址需以 http:// 或 https:// 开头")
            else -> {
                SettingsStore.setServer(getApplication(), value)
                serverUrl = value
                showServerSettings = false
                toast(if (value.isEmpty()) "已清空服务器地址" else "服务器地址已保存")
            }
        }
    }

    fun parse() {
        val url = videoUrl.trim()
        if (url.isEmpty()) {
            toast("请输入链接")
            return
        }
        if (serverUrl.isBlank()) {
            toast("请先设置解析服务器地址")
            openServerSettings()
            return
        }
        isParsing = true
        parseData = null
        videoFileSize = 0L
        resetClipState()
        viewModelScope.launch {
            when (val result = VideoApi.parse(url, serverUrl)) {
                is ParseResult.Success -> {
                    val parsed = result.data
                    val selectedUrl = selectVideoVariantUrl(
                        variants = parsed.variants,
                        preference = downloadQuality,
                        fallbackUrl = parsed.videoUrl
                    )
                    val data = if (selectedUrl.isNotBlank()) {
                        parsed.copy(videoUrl = selectedUrl)
                    } else {
                        parsed
                    }
                    parseData = data
                    toast("解析成功")
                    fetchVideoFileSize(data.videoUrl)
                    ensureClipProbe() // 提前探测时长，供卡片展示与剪辑功能
                }
                is ParseResult.Error -> toast(result.message)
            }
            isParsing = false
        }
    }

    /**
     * 「粘贴并解析」按钮：输入框有内容时以输入框为准直接解析；
     * 输入框为空时读取剪贴板链接，填入后解析。
     */
    fun pasteAndParse() {
        if (videoUrl.isNotBlank()) {
            parse()
            return
        }
        val cm = getApplication<Application>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.text?.toString()
        onPasted(text) // 填入输入框（剪贴板为空时内部会 toast 提示）
        if (videoUrl.isNotBlank()) {
            parse()
        }
    }

    fun download() {
        if (isDownloading) return
        val data = parseData
        if (data == null || data.videoUrl.isBlank()) {
            toast("没有可下载的视频")
            return
        }
        val useCompression = downloadQuality == DownloadQualityPreference.SIZE_FIRST &&
            shouldTranscodeForSizePriority(data.variants, data.videoUrl)
        isDownloading = true
        downloadPhase = DownloadPhase.DOWNLOADING
        downloadPercent = 0
        downloadedBytes = 0L
        downloadTotalBytes = 0L
        viewModelScope.launch {
            try {
                val application = getApplication<Application>()
                val title = data.title.ifBlank { "video" }
                val url = data.videoUrl.trim()
                if (useCompression) {
                    val outcome = VideoDownloader.downloadCompressed(
                        application,
                        url,
                        title,
                        ::onDownloadProgress
                    )
                    toast(
                        when {
                            !outcome.success -> "下载失败"
                            outcome.compressed -> "已压缩并保存到相册"
                            outcome.fallbackToOriginal -> "压缩失败，已保存原视频"
                            outcome.skipReason == CompressionSkipReason.HDR_VIDEO -> "检测到 HDR 视频，已保存原视频"
                            outcome.skipReason == CompressionSkipReason.ALREADY_SMALL -> "原视频已足够小，已保存原视频"
                            outcome.skipReason == CompressionSkipReason.LOW_STORAGE -> "缓存空间不足，已保存原视频"
                            outcome.skipReason == CompressionSkipReason.NO_SIZE_REDUCTION -> "压缩后未变小，已保存原视频"
                            outcome.skipReason == CompressionSkipReason.METADATA_UNAVAILABLE -> "无法读取视频参数，已保存原视频"
                            else -> "下载完成"
                        }
                    )
                } else {
                    val ok = VideoDownloader.download(
                        application,
                        url,
                        title,
                        ::onDownloadProgress
                    )
                    toast(if (ok) "下载完成" else "下载失败")
                }
            } finally {
                isDownloading = false
            }
        }
    }

    private fun onDownloadProgress(progress: DownloadProgress) {
        viewModelScope.launch {
            if (!isDownloading) return@launch
            downloadPhase = progress.phase
            downloadPercent = progress.percent
            downloadedBytes = progress.downloadedBytes
            downloadTotalBytes = when {
                progress.totalBytes > 0L -> progress.totalBytes
                progress.phase == DownloadPhase.DOWNLOADING -> videoFileSize
                else -> 0L
            }
        }
    }

    fun updateDownloadQuality(preference: DownloadQualityPreference) {
        if (downloadQuality == preference) return
        // 下载/剪辑进行中时保持当前地址不变，避免任务使用到一半切换清晰度。
        if (isDownloading || isClipping) return
        downloadQuality = preference
        SettingsStore.setDownloadQuality(getApplication(), preference)

        val data = parseData ?: return
        val selectedUrl = selectVideoVariantUrl(
            variants = data.variants,
            preference = preference,
            fallbackUrl = data.videoUrl
        )
        if (selectedUrl.isBlank() || selectedUrl == data.videoUrl.trim()) return

        parseData = data.copy(videoUrl = selectedUrl)
        videoFileSize = 0L
        resetClipState()
        fetchVideoFileSize(selectedUrl)
        ensureClipProbe()
    }

    private fun fetchVideoFileSize(url: String) {
        if (url.isBlank()) return
        videoFileSize = 0L
        val targetUrl = url.trim()
        viewModelScope.launch {
            val size = VideoDownloader.fetchVideoSize(targetUrl)
            // 防止异步返回时用户已经解析了新的视频；失败(-1)时不要覆盖剪辑探测拿到的有效大小
            if (size > 0 && parseData?.videoUrl?.trim() == targetUrl) {
                videoFileSize = size
            }
        }
    }

    fun onCoverClicked() {
        val data = parseData
        if (data == null || data.coverUrl.isBlank()) {
            toast("没有可保存的封面")
            return
        }
        showCoverSaveDialog = true
    }

    fun dismissCoverSaveDialog() {
        showCoverSaveDialog = false
    }

    fun confirmSaveCover() {
        if (isSavingCover) return
        val data = parseData
        if (data == null || data.coverUrl.isBlank()) return
        showCoverSaveDialog = false
        isSavingCover = true
        viewModelScope.launch {
            val title = data.title.ifBlank { "cover" }
            val ok = VideoDownloader.downloadImage(
                getApplication(),
                data.coverUrl.trim(),
                title
            )
            isSavingCover = false
            toast(if (ok) "封面已保存到相册" else "封面保存失败")
        }
    }

    fun copyTitle() {
        val data = parseData
        if (data == null || data.title.isBlank()) {
            toast("没有可复制的标题")
            return
        }
        copyEvents.tryEmit(data.title)
        toast("标题已复制")
    }

    fun copyAuthorName() {
        val data = parseData
        val name = data?.author?.name
        if (name.isNullOrBlank()) {
            toast("没有可复制的作者名称")
            return
        }
        copyEvents.tryEmit(name)
        toast("作者名称已复制")
    }

    /* ═════════════════════ 剪辑 ═════════════════════ */

    private fun resetClipState() {
        clipProbe = null
        clipProbeKey = null
        clipRangeMode = ClipRangeMode.DURATION
        clipProbing = false
        clipDurationMs = 0L
        clipStartMs = 0L
        clipEndMs = 0L
        clipResultFileName = null
        isClipping = false
        clipPercent = 0
        clipPhaseText = ""
    }

    fun openClipPage() {
        if (parseData == null) {
            toast("请先解析视频")
            return
        }
        showClipPage = true
        ensureClipProbe()
    }

    fun dismissClipPage() {
        if (isClipping) toast("剪辑仍在后台进行，完成后会提示")
        showClipPage = false
    }

    /** 探测视频元数据（时长 + 采样索引），按 URL 缓存，解析成功后会自动预探测 */
    private fun ensureClipProbe() {
        val data = parseData ?: return
        val key = data.videoUrl.trim()
        if (key.isBlank()) return
        if (clipProbeKey == key && clipProbe != null) return
        clipProbeKey = key
        clipProbe = null
        clipDurationMs = 0L
        clipProbing = true
        viewModelScope.launch {
            // 已拿到文件大小时直接复用，省去一次网络请求
            val probed = VideoClipper.probe(key, knownFileSize = videoFileSize)
            // 防止异步返回时用户已解析了新的视频
            if (clipProbeKey == key) {
                clipProbe = probed
                clipDurationMs = when (probed) {
                    is ClipProbe.Ready -> probed.durationMs
                    is ClipProbe.Fallback -> probed.durationMs
                }
                if (clipDurationMs > 0) {
                    // 开始时间与截取时长均由用户输入（输入框默认留空），内部先置零
                    clipStartMs = 0L
                    clipEndMs = 0L
                }
                // 探测顺带拿到文件大小则回填，避免主界面大小一直空白
                val probedSize = when (probed) {
                    is ClipProbe.Ready -> probed.fileSize
                    is ClipProbe.Fallback -> probed.fileSize
                }
                if (videoFileSize <= 0 && probedSize > 0) {
                    videoFileSize = probedSize
                }
                clipProbing = false
            }
        }
    }

    fun selectClipRangeMode(mode: ClipRangeMode) {
        clipRangeMode = mode
    }

    /**
     * 调整截取时长（分/秒输入）：保持开始时间不变，结束时间联动。
     * 超出视频末尾时截到末尾，实际时长随之缩短；输入为空时时长为 0。
     */
    fun setClipDurationKeepingStart(durationMs: Long) {
        if (clipDurationMs <= 0) return
        if (durationMs <= 0L) {
            clipEndMs = clipStartMs
            return
        }
        clipEndMs = (clipStartMs + durationMs).coerceAtMost(clipDurationMs)
    }

    /** 调整结束时间：结束时间不能早于开始时间，也不能超过视频末尾。 */
    fun setClipEnd(posMs: Long) {
        if (clipDurationMs <= 0) return
        val start = clipStartMs.coerceIn(0L, clipDurationMs)
        clipEndMs = posMs.coerceIn(start, clipDurationMs)
    }

    /**
     * 调整开始时间（分/秒时长模式）：保持当前截取时长，结束时间联动。
     * 剩余长度不足当前时长时，结束时间贴到视频末尾，实际时长随之缩短。
     */
    fun setClipStartKeepingDuration(posMs: Long) {
        if (clipDurationMs <= 0) return
        // 视频本身不足 1 秒时，下限退化为视频时长，避免 coerceIn 区间非法
        val minSpan = minOf(MIN_CLIP_SPAN_MS, clipDurationMs)
        val currentSpan = (clipEndMs - clipStartMs).coerceAtLeast(0L)
        // 时长为空（0）时保持为空，不强行补足最小时长
        val span = if (currentSpan == 0L) 0L else currentSpan.coerceIn(minSpan, clipDurationMs)
        val s = posMs.coerceIn(0L, (clipDurationMs - span).coerceAtLeast(0L))
        clipStartMs = s
        clipEndMs = (s + span).coerceAtMost(clipDurationMs)
    }

    /**
     * 调整开始时间（结束时间模式）：保持结束时间不变，开始时间不能晚于结束时间。
     * 尚未设置结束时间时，输入非零开始时间会自动把结束时间落到视频末尾。
     */
    fun setClipStartKeepingEnd(posMs: Long) {
        if (clipDurationMs <= 0) return
        val maxStart = if (clipEndMs > 0L) clipEndMs.coerceAtMost(clipDurationMs) else clipDurationMs
        val s = posMs.coerceIn(0L, maxStart)
        clipStartMs = s
        if (clipEndMs <= 0L && s > 0L) {
            clipEndMs = clipDurationMs
        }
    }

    fun startClipDownload() {
        if (isClipping) return
        val data = parseData ?: return
        val url = data.videoUrl.trim()
        val probe = clipProbe
        if (url.isBlank() || probe == null) {
            toast("视频信息未就绪，请稍候")
            return
        }
        if (clipDurationMs <= 0) {
            toast("无法获取视频时长，暂不支持剪辑")
            return
        }
        if (clipEndMs - clipStartMs < MIN_CLIP_SPAN_MS) {
            toast("请选择至少 1 秒的片段")
            return
        }
        isClipping = true
        clipPercent = 0
        clipPhaseText = "准备剪辑..."
        clipJob = viewModelScope.launch {
            try {
                val result = VideoClipper.clipToGallery(
                    getApplication(),
                    url,
                    data.title.ifBlank { "video" },
                    clipStartMs,
                    clipEndMs,
                    probe,
                    onPhase = { clipPhaseText = phaseText(it) },
                    onPercent = { clipPercent = it }
                )
                when (result) {
                    is ClipResult.Success -> {
                        clipResultFileName = result.fileName
                        toast("剪辑已保存到相册")
                    }
                    is ClipResult.Failure -> toast(result.message)
                }
            } catch (e: CancellationException) {
                toast("已取消剪辑")
                throw e
            } finally {
                isClipping = false
                clipPhaseText = ""
            }
        }
    }

    fun cancelClip() {
        clipJob?.cancel()
        clipJob = null
    }

    /** 关闭完成状态并退出剪辑页 */
    fun dismissClipResult() {
        clipResultFileName = null
        showClipPage = false
    }

    private fun phaseText(phase: ClipPhase): String = when (phase) {
        ClipPhase.DOWNLOADING_SEGMENT -> "正在下载所选片段..."
        ClipPhase.BUILDING -> "正在生成剪辑文件..."
        ClipPhase.DOWNLOADING_FULL -> "服务器不支持分段下载，正在下载完整视频..."
        ClipPhase.TRIMMING -> "正在剪切视频..."
        ClipPhase.SAVING -> "正在保存到相册..."
    }

    companion object {
        private const val MIN_CLIP_SPAN_MS = 1000L
    }
}

/** 快速截取的两种确定方式：输入截取时长，或输入结束时间。 */
enum class ClipRangeMode {
    DURATION,
    END_TIME
}
